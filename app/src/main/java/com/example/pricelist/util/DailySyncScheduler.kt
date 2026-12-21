package com.example.pricelist.util

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.pricelist.worker.AttendanceCheckWorker
import com.example.pricelist.worker.MorningSyncWorker
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Schedules the two daily background jobs with WorkManager:
 *  1. Morning sync — downloads latest items/stock/attendance and notifies the user.
 *  2. Attendance check — checks attendance at the configured time (default 11:00 AM).
 */
object DailySyncScheduler {
    private const val TAG = "DailySyncScheduler"
    private const val WORK_MORNING_SYNC = "daily_morning_sync"
    private const val WORK_ATTENDANCE_CHECK = "daily_attendance_check"

    /**
     * Called on app start. Keeps already-scheduled work untouched so a pending
     * run is never pushed back by simply opening the app.
     */
    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        enqueueMorningSync(appContext, ExistingPeriodicWorkPolicy.KEEP)
        enqueueAttendanceCheck(appContext, ExistingPeriodicWorkPolicy.KEEP)
    }

    /** (Re)schedules morning sync using the persisted time. */
    fun scheduleMorningSync(context: Context) {
        enqueueMorningSync(context.applicationContext, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    /** Persists a new morning sync time and reschedules at that time. */
    fun scheduleDailySync(context: Context, hour: Int, minute: Int) {
        val appContext = context.applicationContext
        AppPrefs.setMorningSyncTime(appContext, hour, minute)
        enqueueMorningSync(appContext, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    /** (Re)schedules the attendance check using the persisted time. */
    fun scheduleAttendanceCheck(context: Context) {
        enqueueAttendanceCheck(context.applicationContext, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    /** Persists a new attendance check time and reschedules at that time. */
    fun scheduleAttendanceCheck(context: Context, hour: Int, minute: Int) {
        val appContext = context.applicationContext
        AppPrefs.setAttendanceCheckTime(appContext, hour, minute)
        enqueueAttendanceCheck(appContext, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE)
    }

    private fun enqueueMorningSync(context: Context, policy: ExistingPeriodicWorkPolicy) {
        val workManager = WorkManager.getInstance(context)

        if (!AppPrefs.isDailySyncEnabled(context)) {
            workManager.cancelUniqueWork(WORK_MORNING_SYNC)
            Log.d(TAG, "Morning sync disabled")
            return
        }

        val hour = AppPrefs.getMorningSyncHour(context)
        val minute = AppPrefs.getMorningSyncMinute(context)
        val delay = delayUntilNext(hour, minute)

        val request = PeriodicWorkRequestBuilder<MorningSyncWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag("daily_sync")
            .build()

        workManager.enqueueUniquePeriodicWork(WORK_MORNING_SYNC, policy, request)
        Log.d(TAG, "Morning sync scheduled daily at $hour:${"%02d".format(minute)} (fires in ${delay / 60000} min, policy=$policy)")
    }

    private fun enqueueAttendanceCheck(context: Context, policy: ExistingPeriodicWorkPolicy) {
        val workManager = WorkManager.getInstance(context)

        if (!AppPrefs.isAttendanceCheckEnabled(context)) {
            workManager.cancelUniqueWork(WORK_ATTENDANCE_CHECK)
            Log.d(TAG, "Attendance check disabled")
            return
        }

        val hour = AppPrefs.getAttendanceCheckHour(context)
        val minute = AppPrefs.getAttendanceCheckMinute(context)
        val delay = delayUntilNext(hour, minute)

        val request = PeriodicWorkRequestBuilder<AttendanceCheckWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag("attendance_check")
            .build()

        workManager.enqueueUniquePeriodicWork(WORK_ATTENDANCE_CHECK, policy, request)
        Log.d(TAG, "Attendance check scheduled daily at $hour:${"%02d".format(minute)} (fires in ${delay / 60000} min, policy=$policy)")
    }

    /** Milliseconds from now until the next occurrence of [hour]:[minute]. */
    fun delayUntilNext(hour: Int, minute: Int): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!next.after(now)) {
            next.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(0L)
    }

    fun formatTime(hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(cal.timeInMillis))
    }
}
