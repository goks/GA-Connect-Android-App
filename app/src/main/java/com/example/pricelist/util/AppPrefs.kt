package com.example.pricelist.util

import android.content.Context
import androidx.core.content.edit

object AppPrefs {
    private const val PREFS_NAME = "app_prefs"
    private const val KEY_FIRST_SYNC_DONE = "first_sync_done"
    private const val KEY_LAST_SYNC_TIME = "last_sync_time"
    private const val KEY_STOCK_LAST_SYNC_TIME = "stock_last_sync_time"
    private const val KEY_SHOW_MULTIPLE_PRICES = "show_multiple_prices"
    private const val KEY_SHOW_PURCHASE_PRICE = "show_purchase_price"
    private const val KEY_SHOW_STOCK = "show_stock"
    private const val KEY_SCHEMA_MIGRATION_DONE = "schema_migration_v3_done"
    private const val KEY_DAILY_SYNC_ENABLED = "daily_sync_enabled"
    private const val KEY_MORNING_SYNC_HOUR = "morning_sync_hour"
    private const val KEY_MORNING_SYNC_MINUTE = "morning_sync_minute"
    private const val KEY_ATTENDANCE_CHECK_ENABLED = "attendance_check_enabled"
    private const val KEY_ATTENDANCE_CHECK_HOUR = "attendance_check_hour"
    private const val KEY_ATTENDANCE_CHECK_MINUTE = "attendance_check_minute"
    private const val KEY_LAST_DAILY_SYNC_TIME = "last_daily_sync_time"
    private const val KEY_LAST_ATTENDANCE_CHECK_TIME = "last_attendance_check_time"

    const val DEFAULT_MORNING_SYNC_HOUR = 8
    const val DEFAULT_MORNING_SYNC_MINUTE = 0
    const val DEFAULT_ATTENDANCE_CHECK_HOUR = 11
    const val DEFAULT_ATTENDANCE_CHECK_MINUTE = 0

    fun isFirstSyncDone(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FIRST_SYNC_DONE, false)
    }

    fun setFirstSyncDone(context: Context, done: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_FIRST_SYNC_DONE, done)
            }
    }

    fun getLastSyncTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_TIME, 0L)
    }

    fun setLastSyncTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong(KEY_LAST_SYNC_TIME, time)
            }
    }

    fun getStockLastSyncTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_STOCK_LAST_SYNC_TIME, 0L)
    }

    fun setStockLastSyncTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong(KEY_STOCK_LAST_SYNC_TIME, time)
            }
    }

    fun getAttendanceLastSyncTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong("attendance_last_sync_time", 0L)
    }

    fun setAttendanceLastSyncTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong("attendance_last_sync_time", time)
            }
    }

    fun isShowMultiplePricesEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_MULTIPLE_PRICES, false)
    }

    fun setShowMultiplePricesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_SHOW_MULTIPLE_PRICES, enabled)
            }
    }

    fun isShowPurchasePriceEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_PURCHASE_PRICE, false)
    }

    fun setShowPurchasePriceEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_SHOW_PURCHASE_PRICE, enabled)
            }
    }

    fun isShowStockEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_STOCK, false)
    }

    fun setShowStockEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_SHOW_STOCK, enabled)
            }
    }

    fun isSchemaMigrationDone(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SCHEMA_MIGRATION_DONE, false)
    }

    fun setSchemaMigrationDone(context: Context, done: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_SCHEMA_MIGRATION_DONE, done)
            }
    }

    fun isDailySyncEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DAILY_SYNC_ENABLED, true)
    }

    fun setDailySyncEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_DAILY_SYNC_ENABLED, enabled)
            }
    }

    fun getMorningSyncHour(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_MORNING_SYNC_HOUR, DEFAULT_MORNING_SYNC_HOUR)
    }

    fun setMorningSyncHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putInt(KEY_MORNING_SYNC_HOUR, hour)
            }
    }

    fun getMorningSyncMinute(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_MORNING_SYNC_MINUTE, DEFAULT_MORNING_SYNC_MINUTE)
    }

    fun setMorningSyncMinute(context: Context, minute: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putInt(KEY_MORNING_SYNC_MINUTE, minute)
            }
    }

    fun setMorningSyncTime(context: Context, hour: Int, minute: Int) {
        setMorningSyncHour(context, hour)
        setMorningSyncMinute(context, minute)
    }

    fun isAttendanceCheckEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ATTENDANCE_CHECK_ENABLED, true)
    }

    fun setAttendanceCheckEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_ATTENDANCE_CHECK_ENABLED, enabled)
            }
    }

    fun getAttendanceCheckHour(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ATTENDANCE_CHECK_HOUR, DEFAULT_ATTENDANCE_CHECK_HOUR)
    }

    fun setAttendanceCheckHour(context: Context, hour: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putInt(KEY_ATTENDANCE_CHECK_HOUR, hour)
            }
    }

    fun getAttendanceCheckMinute(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ATTENDANCE_CHECK_MINUTE, DEFAULT_ATTENDANCE_CHECK_MINUTE)
    }

    fun setAttendanceCheckMinute(context: Context, minute: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putInt(KEY_ATTENDANCE_CHECK_MINUTE, minute)
            }
    }

    fun setAttendanceCheckTime(context: Context, hour: Int, minute: Int) {
        setAttendanceCheckHour(context, hour)
        setAttendanceCheckMinute(context, minute)
    }

    fun getLastDailySyncTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_DAILY_SYNC_TIME, 0L)
    }

    fun setLastDailySyncTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong(KEY_LAST_DAILY_SYNC_TIME, time)
            }
    }

    fun getLastAttendanceCheckTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_ATTENDANCE_CHECK_TIME, 0L)
    }

    fun setLastAttendanceCheckTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong(KEY_LAST_ATTENDANCE_CHECK_TIME, time)
            }
    }
}