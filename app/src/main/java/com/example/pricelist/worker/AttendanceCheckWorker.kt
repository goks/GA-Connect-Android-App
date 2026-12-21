package com.example.pricelist.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.pricelist.util.AppPrefs
import com.example.pricelist.util.AttendanceCheckSummary
import com.example.pricelist.util.AttendanceSyncManager
import com.example.pricelist.util.AuthSession
import com.example.pricelist.util.SyncNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Runs every day around the user-configured attendance check time (default 11:00 AM).
 * Syncs attendance and notifies the admin with a present/absent summary for today.
 */
class AttendanceCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val tag = "AttendanceCheckWorker"

        val user = AuthSession.resolveCurrentUser()
        if (user == null) {
            Log.d(tag, "No signed-in user, skipping attendance check")
            return Result.success()
        }
        if (!AuthSession.isAdmin(user)) {
            Log.d(tag, "Not an admin, skipping attendance check")
            return Result.success()
        }

        val outcome = try {
            withTimeout(120_000L) { AttendanceSyncManager.sync(context) }
        } catch (e: TimeoutCancellationException) {
            Log.e(tag, "Attendance check timed out", e)
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(tag, "Attendance check failed", e)
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }

        AppPrefs.setLastAttendanceCheckTime(context, System.currentTimeMillis())

        val message = buildAttendanceMessage(outcome.summary)

        SyncNotifier.notifyAttendanceCheck(context, message)
        Log.d(tag, "Attendance check complete: $message")
        return Result.success()
    }

    /**
     * Builds the notification body. Lists the names of staff who are NOT present
     * (absentees) for today — present staff names are never included.
     */
    private fun buildAttendanceMessage(summary: AttendanceCheckSummary): String {
        if (summary.totalStaff == 0) {
            return "Attendance synced. No staff attendance found for today."
        }

        val builder = StringBuilder()
        if (summary.absentNames.isEmpty()) {
            builder.append("All ${summary.totalStaff} staff are present.")
        } else {
            val absentCount = summary.absentNames.size
            val shown = summary.absentNames.take(MAX_ABSENT_NAMES).joinToString(", ")
            val more = if (absentCount > MAX_ABSENT_NAMES) {
                " +${absentCount - MAX_ABSENT_NAMES} more"
            } else ""
            builder.append("Absentees ($absentCount/${summary.totalStaff}): $shown$more")
            builder.append("\nPresent: ${summary.presentCount}/${summary.totalStaff}")
        }
        return builder.toString()
    }

    private companion object {
        const val MAX_ABSENT_NAMES = 20
    }
}
