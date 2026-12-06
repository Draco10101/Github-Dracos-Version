package com.example.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.model.BackgroundSyncWorkState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

data class BackgroundSyncWorkSummary(
    val state: BackgroundSyncWorkState = BackgroundSyncWorkState.IDLE,
    val lastSyncedCount: Int = 0
)

object CyberLabSyncScheduler {
    const val TAG_ACTIVITY_SYNC = "cyberlab_activity_sync"
    const val TAG_PERIODIC_SYNC = "cyberlab_periodic_activity_sync"

    fun offlineSyncWorkName(userId: String): String = "cyberlab_offline_sync_$userId"

    fun periodicSyncWorkName(userId: String): String = "cyberlab_periodic_sync_$userId"

    private fun networkConnectedConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun enqueueOfflineSync(
        context: Context,
        userId: String,
        replaceExisting: Boolean = true
    ) {
        if (userId.isBlank()) return
        val request = OneTimeWorkRequestBuilder<ActivityLogSyncWorker>()
            .setConstraints(networkConnectedConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to userId))
            .addTag(TAG_ACTIVITY_SYNC)
            .build()

        val policy = if (replaceExisting) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(offlineSyncWorkName(userId), policy, request)
    }

    fun schedulePeriodicSync(
        context: Context,
        userId: String
    ) {
        if (userId.isBlank()) return
        val request = PeriodicWorkRequestBuilder<ActivityLogSyncWorker>(15L, TimeUnit.MINUTES)
            .setConstraints(networkConnectedConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1L, TimeUnit.MINUTES)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to userId))
            .addTag(TAG_PERIODIC_SYNC)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(
                periodicSyncWorkName(userId),
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
    }

    fun cancelOfflineSync(context: Context, userId: String) {
        if (userId.isBlank()) return
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(offlineSyncWorkName(userId))
    }

    fun cancelUserSync(context: Context, userId: String) {
        if (userId.isBlank()) return
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.cancelUniqueWork(offlineSyncWorkName(userId))
        manager.cancelUniqueWork(periodicSyncWorkName(userId))
    }

    fun observeSyncWorkStatus(
        context: Context,
        userId: String
    ): Flow<BackgroundSyncWorkSummary> {
        return WorkManager.getInstance(context.applicationContext)
            .getWorkInfosForUniqueWorkFlow(offlineSyncWorkName(userId))
            .map { infos ->
                val latest = infos.firstOrNull() ?: return@map BackgroundSyncWorkSummary()
                val mappedState = when (latest.state) {
                    WorkInfo.State.ENQUEUED,
                    WorkInfo.State.BLOCKED -> {
                        if (latest.runAttemptCount > 0) {
                            BackgroundSyncWorkState.RETRYING
                        } else {
                            BackgroundSyncWorkState.QUEUED_FOR_NETWORK
                        }
                    }
                    WorkInfo.State.RUNNING -> BackgroundSyncWorkState.RUNNING
                    WorkInfo.State.SUCCEEDED -> BackgroundSyncWorkState.SUCCEEDED
                    WorkInfo.State.FAILED -> BackgroundSyncWorkState.FAILED
                    WorkInfo.State.CANCELLED -> BackgroundSyncWorkState.IDLE
                }
                val syncedCount = latest.outputData.getInt(ActivityLogSyncWorker.KEY_SYNCED_COUNT, 0)
                BackgroundSyncWorkSummary(
                    state = mappedState,
                    lastSyncedCount = syncedCount
                )
            }
    }
}
