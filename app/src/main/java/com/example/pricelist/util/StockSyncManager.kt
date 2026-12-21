package com.example.pricelist.util

import android.content.Context
import android.util.Log
import com.example.pricelist.data.AppDatabase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Headless stock-change checker used by the daily morning sync worker.
 * Mirrors StockChangeChecker but stores alerts without any UI (Toasts).
 */
object StockSyncManager {
    private const val TAG = "StockSyncManager"

    /** Returns the number of new stock change alerts stored, or 0 if none/failed. */
    suspend fun checkForNewStock(context: Context): Int {
        if (FirebaseAuth.getInstance().currentUser == null) {
            Log.w(TAG, "User not authenticated, skipping stock check")
            return 0
        }
        return try {
            val db = FirebaseFirestore.getInstance()
            val lastStockSyncTime = AppPrefs.getStockLastSyncTime(context)

            val documentSnapshot = db.collection("DB_Service")
                .document("stock_changes_snapshot")
                .get()
                .await()

            if (!documentSnapshot.exists()) {
                Log.w(TAG, "Stock changes snapshot document doesn't exist")
                return 0
            }

            @Suppress("UNCHECKED_CAST")
            val changes = (documentSnapshot.get("changes") as? List<*>)?.mapNotNull {
                it as? Map<String, Any>
            }
            if (changes.isNullOrEmpty()) {
                Log.d(TAG, "No changes found in the document")
                return 0
            }

            val updatedAtValue = documentSnapshot.get("updatedAt")
            val documentUpdatedAtMillis = when (updatedAtValue) {
                is com.google.firebase.Timestamp -> updatedAtValue.toDate().time
                is String -> {
                    try {
                        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSSSS", Locale.getDefault())
                        sdf.timeZone = TimeZone.getTimeZone("UTC")
                        sdf.parse(updatedAtValue)?.time
                    } catch (_: Exception) {
                        try {
                            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.getDefault()).apply {
                                timeZone = TimeZone.getTimeZone("UTC")
                            }.parse(updatedAtValue)?.time
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                else -> null
            } ?: System.currentTimeMillis()

            if (documentUpdatedAtMillis <= lastStockSyncTime) {
                Log.d(TAG, "No new stock changes since last sync")
                return 0
            }

            val itemDao = AppDatabase.getInstance(context).itemDao()
            var storedCount = 0
            for (item in changes) {
                val name = item["Name"] as? String ?: continue
                val delta = (item["delta"] as? Number)?.toInt() ?: 0
                val masterCodeRaw = item["MasterCode"]
                val masterCode = when (masterCodeRaw) {
                    is Number -> masterCodeRaw.toString()
                    is String -> masterCodeRaw
                    else -> ""
                }
                val unit = itemDao.getItemByMasterCode(masterCode)?.Unit ?: "unit"
                val message = "$name $delta $unit added."

                StockAlertStore.addAlert(
                    context,
                    StockAlert(
                        message = message,
                        timestamp = System.currentTimeMillis(),
                        updatedAt = documentUpdatedAtMillis,
                        delta = delta,
                        unit = unit,
                        masterCode = masterCode
                    )
                )
                storedCount++
            }

            AppPrefs.setStockLastSyncTime(context, documentUpdatedAtMillis)
            Log.d(TAG, "Stored $storedCount stock change alerts")
            storedCount
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "Stock check failed", e)
            0
        }
    }
}

