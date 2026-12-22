package com.example.pricelist.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.pricelist.MainActivity
import com.example.pricelist.R

object SyncNotifier {
    const val CHANNEL_DAILY_SYNC = "daily_sync_channel"
    const val CHANNEL_ATTENDANCE_CHECK = "attendance_check_channel"
    private const val NOTIFICATION_ID_SYNC = 2001
    private const val NOTIFICATION_ID_ATTENDANCE = 2002

    private fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DAILY_SYNC,
                    "Daily Sync",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Daily morning update sync notifications"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ATTENDANCE_CHECK,
                    "Attendance Check",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Daily attendance check notifications"
                }
            )
        }
    }

    fun notifyUpdatesSynced(context: Context, message: String) {
        showNotification(
            context = context,
            channelId = CHANNEL_DAILY_SYNC,
            notificationId = NOTIFICATION_ID_SYNC,
            title = "Latest updates synced",
            message = message
        )
    }

    fun notifyAttendanceCheck(context: Context, message: String) {
        showNotification(
            context = context,
            channelId = CHANNEL_ATTENDANCE_CHECK,
            notificationId = NOTIFICATION_ID_ATTENDANCE,
            title = "Attendance Check",
            message = message,
            openAttendance = true
        )
    }

    private fun showNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        message: String,
        openAttendance: Boolean = false
    ) {
        if (!NotificationPermissionUtil.checkNotificationPermission(context)) return

        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            if (openAttendance) {
                putExtra(MainActivity.EXTRA_OPEN_ATTENDANCE, true)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between check and notify — ignore.
        }
    }
}

