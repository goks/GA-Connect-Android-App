package com.example.pricelist

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.pricelist.ui.theme.PriceListTheme
import com.example.pricelist.util.AnalyticsManager
import com.example.pricelist.util.DailySyncScheduler

class MainActivity : ComponentActivity() {
    private var openStockAlerts: Boolean = false
    private var openAttendance: Boolean = false
    private var highlightMasterCode: String? = null
    private var openRoute: String? = null
    private var focusSearch: Boolean = false
    private var attendanceRequest by mutableIntStateOf(0)
    private var stockAlertsRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize Analytics
        AnalyticsManager.initialize(this)
        AnalyticsManager.logSessionStart(this)

        // Schedule daily morning sync + attendance check (WorkManager)
        DailySyncScheduler.rescheduleAll(this)

        // Request notification permission if needed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }

        openStockAlerts = intent?.getBooleanExtra(EXTRA_OPEN_STOCK_ALERTS, false) == true
        openAttendance = intent?.getBooleanExtra(EXTRA_OPEN_ATTENDANCE, false) == true
        highlightMasterCode = intent?.getStringExtra(EXTRA_HIGHLIGHT_MASTER_CODE)
        openRoute = intent?.getStringExtra(EXTRA_OPEN_ROUTE)
        focusSearch = intent?.getBooleanExtra(EXTRA_FOCUS_SEARCH, false) == true

        setContent {
            PriceListTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavHost(
                        startStockAlerts = openStockAlerts,
                        startAttendance = openAttendance,
                        attendanceRequest = attendanceRequest,
                        stockAlertsRequest = stockAlertsRequest,
                        highlightMasterCode = highlightMasterCode,
                        startRoute = openRoute,
                        focusSearch = focusSearch
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            intent.getBooleanExtra(EXTRA_OPEN_ATTENDANCE, false) -> attendanceRequest++
            intent.getBooleanExtra(EXTRA_OPEN_STOCK_ALERTS, false) -> stockAlertsRequest++
        }
    }

    companion object {
        const val EXTRA_OPEN_STOCK_ALERTS = "open_stock_alerts"
        const val EXTRA_OPEN_ATTENDANCE = "open_attendance"
        const val EXTRA_HIGHLIGHT_MASTER_CODE = "highlight_master_code"
        const val EXTRA_OPEN_ROUTE = "open_route"
        const val EXTRA_FOCUS_SEARCH = "focus_search"
    }
}