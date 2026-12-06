package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.DeviceIdentityStore
import com.example.data.local.OfflineModeStore
import com.example.data.repository.CyberLabRepository
import com.example.security.CyberLabBiometricManager
import com.example.security.configureAppCheck
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await

internal data class BackgroundSyncOutcome(
    val syncedCount: Int,
    val remainingPendingCount: Int
)

internal fun interface PendingLogSynchronizer {
    suspend fun syncPending(userId: String): kotlin.Result<BackgroundSyncOutcome>
}

class ActivityLogSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val synchronizer = testSynchronizer
        if (synchronizer != null) {
            val targetUid = inputData.getString(KEY_USER_ID)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(workDataOf(KEY_ERROR_REASON to "missing_user_id"))
            return executeSync(targetUid, synchronizer)
        }

        if (FirebaseApp.getApps(applicationContext).isEmpty()) {
            FirebaseApp.initializeApp(applicationContext)
        }
        configureAppCheck(applicationContext, null)

        val currentUser = Firebase.auth.currentUser
        val currentUid = currentUser?.uid
        val requestedUid = inputData.getString(KEY_USER_ID)?.takeIf { it.isNotBlank() } ?: currentUid
        if (requestedUid.isNullOrBlank() || currentUser == null || currentUid != requestedUid) {
            Log.i(TAG, "Skipping background sync because user is signed out or mismatched.")
            return Result.success(
                workDataOf(
                    KEY_SYNCED_COUNT to 0,
                    KEY_SKIPPED_REASON to "auth_unavailable"
                )
            )
        }

        if (OfflineModeStore.isManualOfflineMode(applicationContext, requestedUid)) {
            Log.i(TAG, "Skipping background sync while manual offline mode is active.")
            return Result.success(
                workDataOf(
                    KEY_SYNCED_COUNT to 0,
                    KEY_SKIPPED_REASON to "manual_offline_mode"
                )
            )
        }

        val tokenResult = runCatching { currentUser.getIdToken(false).await() }
        tokenResult.exceptionOrNull()?.let { tokenError ->
            if (tokenError is CancellationException) throw tokenError
            Log.w(TAG, "Unable to refresh Firebase Auth token before background sync.", tokenError)
        }

        val repository = CyberLabRepository(applicationContext)
        repository.setCloudNetworkEnabled(true)

        val alwaysOnline = OfflineModeStore.isAlwaysOnlineAccountServer(applicationContext, requestedUid)
        val productionSynchronizer = PendingLogSynchronizer { uid ->
            val syncResult = repository.syncPendingWrites(uid)
            if (syncResult.isSuccess && alwaysOnline) {
                val snapshot = DeviceIdentityStore.captureFirmwareSnapshot(applicationContext)
                val biometricManager = CyberLabBiometricManager(applicationContext)
                val readiness = biometricManager.evaluateReadiness()
                val prefs = biometricManager.observePreferences(uid).first()
                val isDeviceProtected = readiness == com.example.security.BiometricReadiness.BIOMETRIC_READY ||
                    readiness == com.example.security.BiometricReadiness.DEVICE_CREDENTIAL_ONLY
                val deviceSyncResult = repository.syncDeviceRegistration(
                    userId = uid,
                    snapshot = snapshot,
                    alwaysOnlineEnabled = true,
                    biometricProtected = isDeviceProtected && prefs.biometricLockEnabled,
                    passkeysReady = prefs.passkeysAuthEnabled && !prefs.passkeyCredentialId.isNullOrBlank()
                )
                val deviceError = deviceSyncResult.exceptionOrNull()
                if (deviceError != null) {
                    return@PendingLogSynchronizer kotlin.Result.failure(deviceError)
                }
            }
            syncResult.map { syncedCount ->
                BackgroundSyncOutcome(
                    syncedCount = syncedCount,
                    remainingPendingCount = repository.getPendingSyncCount(uid)
                )
            }
        }
        return executeSync(requestedUid, productionSynchronizer)
    }

    private suspend fun executeSync(
        userId: String,
        synchronizer: PendingLogSynchronizer
    ): Result {
        return try {
            val outcomeResult = synchronizer.syncPending(userId)
            outcomeResult.fold(
                onSuccess = { outcome ->
                    if (outcome.remainingPendingCount <= 0) {
                        Log.i(TAG, "WorkManager synced ${outcome.syncedCount} local Room records to Firestore.")
                        Result.success(
                            workDataOf(
                                KEY_SYNCED_COUNT to outcome.syncedCount,
                                KEY_SYNCED_AT_MS to System.currentTimeMillis()
                            )
                        )
                    } else if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                        Log.w(
                            TAG,
                            "${outcome.remainingPendingCount} local records still pending after attempt $runAttemptCount; scheduling retry."
                        )
                        Result.retry()
                    } else {
                        Result.failure(
                            workDataOf(
                                KEY_SYNCED_COUNT to outcome.syncedCount,
                                KEY_REMAINING_COUNT to outcome.remainingPendingCount,
                                KEY_ERROR_REASON to "max_retries_exceeded"
                            )
                        )
                    }
                },
                onFailure = { error ->
                    classifyFailure(error)
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            classifyFailure(e)
        }
    }

    private fun classifyFailure(error: Throwable): Result {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

        val isPermanentAuthOrRuleError = error is IllegalStateException ||
            error is SecurityException ||
            firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
            firestoreError?.code == FirebaseFirestoreException.Code.UNAUTHENTICATED

        return if (isPermanentAuthOrRuleError || runAttemptCount >= MAX_RETRY_ATTEMPTS) {
            Log.e(TAG, "Background sync failed permanently", error)
            Result.failure(
                workDataOf(
                    KEY_ERROR_REASON to (error.message ?: "sync_failed")
                )
            )
        } else {
            Log.w(TAG, "Transient background sync error on attempt $runAttemptCount; retrying.", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "CyberLabSyncWorker"
        const val KEY_USER_ID = "user_id"
        const val KEY_SYNCED_COUNT = "synced_count"
        const val KEY_SYNCED_AT_MS = "synced_at_ms"
        const val KEY_REMAINING_COUNT = "remaining_count"
        const val KEY_SKIPPED_REASON = "skipped_reason"
        const val KEY_ERROR_REASON = "error_reason"
        const val MAX_RETRY_ATTEMPTS = 5

        @Volatile
        internal var testSynchronizer: PendingLogSynchronizer? = null
    }
}
