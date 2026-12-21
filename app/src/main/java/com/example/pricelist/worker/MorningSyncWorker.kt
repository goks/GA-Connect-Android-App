package com.example.pricelist.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.pricelist.data.AppDatabase
import com.example.pricelist.data.Repository
import com.example.pricelist.data.SyncResult
import com.example.pricelist.util.AppPrefs
import com.example.pricelist.util.AttendanceSyncManager
import com.example.pricelist.util.AuthSession
import com.example.pricelist.util.StockSyncManager
import com.example.pricelist.util.SyncNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Runs every morning at the user-configured time.
 *  - Item / price list delta sync (Firestore -> Room)
 *  - Stock change alerts
 *  - For admins: sensitive data enrichment + attendance sync
 *  - Posts a "Latest updates synced" notification
 */
class MorningSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val tag = "MorningSyncWorker"

        val user = AuthSession.resolveCurrentUser()
        if (user == null) {
            Log.d(tag, "No signed-in user, skipping morning sync")
            return Result.success()
        }
        val isAdmin = AuthSession.isAdmin(user)

        val dao = AppDatabase.getInstance(context).itemDao()
        val repo = Repository(dao)

        val syncResult: SyncResult = try {
            withTimeout(180_000L) {
                repo.sync(context, isAdmin)
            }.also {
                AppPrefs.setFirstSyncDone(context, true)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(tag, "Morning item sync timed out", e)
            return retryOrSkipToday()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(tag, "Morning item sync failed", e)
            return retryOrSkipToday()
        }

        // Admin-only extras: sensitive prices and attendance data
        var attendanceSynced = false
        if (isAdmin) {
            try {
                withTimeout(90_000L) { repo.enrichSensitiveDataInBackground(true) }
            } catch (e: TimeoutCancellationException) {
                Log.w(tag, "Sensitive data enrichment timed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(tag, "Sensitive data enrichment failed", e)
            }

            try {
                withTimeout(90_000L) { AttendanceSyncManager.sync(context) }
                attendanceSynced = true
            } catch (e: TimeoutCancellationException) {
                Log.w(tag, "Attendance sync timed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(tag, "Attendance sync failed", e)
            }
        }

        // Stock change alerts (all users)
        val stockChanges = try {
            StockSyncManager.checkForNewStock(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "Stock check failed", e)
            0
        }

        AppPrefs.setLastDailySyncTime(context, System.currentTimeMillis())

        val parts = mutableListOf<String>()
        if (syncResult.updatedItems > 0) {
            parts.add("${syncResult.updatedItems} item${plural(syncResult.updatedItems)} updated")
        }
        if (syncResult.newItems > 0) {
            parts.add("${syncResult.newItems} new item${plural(syncResult.newItems)}")
        }
        if (syncResult.deletedItems > 0) {
            parts.add("${syncResult.deletedItems} item${plural(syncResult.deletedItems)} removed")
        }
        if (stockChanges > 0) {
            parts.add("$stockChanges stock update${plural(stockChanges)}")
        }
        if (isAdmin && attendanceSynced) {
            parts.add("attendance synced")
        }

        val message = if (parts.isEmpty()) {
            "Everything is up to date. Latest data has been synced."
        } else {
            "Latest updates synced: " + parts.joinToString(", ") + "."
        }

        SyncNotifier.notifyUpdatesSynced(context, message)
        Log.d(tag, "Morning sync complete: $message")
        return Result.success()
    }

    private fun retryOrSkipToday(): Result =
        if (runAttemptCount < 3) Result.retry() else Result.success()

    private fun plural(count: Int): String = if (count == 1) "" else "s"
}
