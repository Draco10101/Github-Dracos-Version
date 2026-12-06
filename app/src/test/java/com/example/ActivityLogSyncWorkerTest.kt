package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.data.sync.ActivityLogSyncWorker
import com.example.data.sync.BackgroundSyncOutcome
import com.example.data.sync.CyberLabSyncScheduler
import com.example.data.sync.PendingLogSynchronizer
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ActivityLogSyncWorkerTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        val config = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    @After
    fun tearDown() {
        ActivityLogSyncWorker.testSynchronizer = null
        WorkManager.getInstance(context).cancelAllWork()
    }

    @Test
    fun `worker returns success with synced count when Room logs flush cleanly`() = runTest {
        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer { uid ->
            assertEquals("user-sync-1", uid)
            Result.success(BackgroundSyncOutcome(syncedCount = 4, remainingPendingCount = 0))
        }

        val worker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-1"))
            .build()

        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertEquals(4, output.getInt(ActivityLogSyncWorker.KEY_SYNCED_COUNT, -1))
    }

    @Test
    fun `worker requests retry when transient network error occurs`() = runTest {
        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer {
            Result.failure(IOException("Network unavailable"))
        }

        val worker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-2"))
            .setRunAttemptCount(1)
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun `worker requests retry when partial records remain pending within retry budget`() = runTest {
        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer {
            Result.success(BackgroundSyncOutcome(syncedCount = 2, remainingPendingCount = 1))
        }

        val worker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-3"))
            .setRunAttemptCount(1)
            .build()

        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.retry(), result)
    }

    @Test
    fun `worker fails permanently on auth mismatch or exceeded retry attempts`() = runTest {
        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer {
            Result.failure(IllegalStateException("Auth mismatch"))
        }

        val permanentWorker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-4"))
            .build()

        val permanentResult = permanentWorker.doWork()
        assertTrue(permanentResult is ListenableWorker.Result.Failure)

        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer {
            Result.failure(
                com.google.firebase.firestore.FirebaseFirestoreException(
                    "PERMISSION_DENIED: Missing or insufficient permissions.",
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                )
            )
        }
        val permissionDeniedWorker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-perm"))
            .setRunAttemptCount(0)
            .build()

        val permissionDeniedResult = permissionDeniedWorker.doWork()
        assertTrue(permissionDeniedResult is ListenableWorker.Result.Failure)

        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer {
            Result.failure(IOException("Still offline"))
        }
        val exhaustedWorker = TestListenableWorkerBuilder<ActivityLogSyncWorker>(context)
            .setInputData(workDataOf(ActivityLogSyncWorker.KEY_USER_ID to "user-sync-4"))
            .setRunAttemptCount(ActivityLogSyncWorker.MAX_RETRY_ATTEMPTS)
            .build()

        val exhaustedResult = exhaustedWorker.doWork()
        assertTrue(exhaustedResult is ListenableWorker.Result.Failure)
    }

    @Test
    fun `scheduler waits for connected network constraint and executes sync once restored`() {
        var invokedForUser: String? = null
        ActivityLogSyncWorker.testSynchronizer = PendingLogSynchronizer { uid ->
            invokedForUser = uid
            Result.success(BackgroundSyncOutcome(syncedCount = 3, remainingPendingCount = 0))
        }

        val userId = "user-offline-queue"
        CyberLabSyncScheduler.enqueueOfflineSync(context, userId, replaceExisting = true)

        val workManager = WorkManager.getInstance(context)
        val workName = CyberLabSyncScheduler.offlineSyncWorkName(userId)
        val initialInfos = workManager.getWorkInfosForUniqueWork(workName).get()
        assertEquals(1, initialInfos.size)
        val initialInfo = initialInfos.first()
        assertEquals(WorkInfo.State.ENQUEUED, initialInfo.state)
        assertEquals(NetworkType.CONNECTED, initialInfo.constraints.requiredNetworkType)

        // Simulate internet connectivity restoration via WorkManager TestDriver
        val testDriver = WorkManagerTestInitHelper.getTestDriver(context)!!
        testDriver.setAllConstraintsMet(initialInfo.id)

        val completedInfos = workManager.getWorkInfosForUniqueWork(workName).get()
        assertEquals(WorkInfo.State.SUCCEEDED, completedInfos.first().state)
        assertEquals(userId, invokedForUser)
        assertEquals(3, completedInfos.first().outputData.getInt(ActivityLogSyncWorker.KEY_SYNCED_COUNT, -1))
    }

    @Test
    fun `scheduler registers periodic background sync with connected network constraint`() {
        val userId = "user-periodic"
        CyberLabSyncScheduler.schedulePeriodicSync(context, userId)

        val workManager = WorkManager.getInstance(context)
        val infos = workManager.getWorkInfosForUniqueWork(
            CyberLabSyncScheduler.periodicSyncWorkName(userId)
        ).get()

        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos.first().constraints.requiredNetworkType)
        assertTrue(infos.first().tags.contains(CyberLabSyncScheduler.TAG_PERIODIC_SYNC))
    }

    @Test
    fun `manual offline mode store persists per-user toggle state cleanly`() = runTest {
        val userId = "user-offline-${System.nanoTime()}"
        val otherUser = "user-online-${System.nanoTime()}"

        org.junit.Assert.assertFalse(com.example.data.local.OfflineModeStore.isManualOfflineMode(context, userId))
        com.example.data.local.OfflineModeStore.setManualOfflineMode(context, userId, true)

        assertTrue(com.example.data.local.OfflineModeStore.isManualOfflineMode(context, userId))
        org.junit.Assert.assertFalse(com.example.data.local.OfflineModeStore.isManualOfflineMode(context, otherUser))

        com.example.data.local.OfflineModeStore.setManualOfflineMode(context, userId, false)
        org.junit.Assert.assertFalse(com.example.data.local.OfflineModeStore.isManualOfflineMode(context, userId))
    }
}
