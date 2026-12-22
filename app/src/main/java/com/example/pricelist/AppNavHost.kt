package com.example.pricelist

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.pricelist.ui.AdminScreen
import com.example.pricelist.ui.BrochureScreen
import com.example.pricelist.ui.HomeScreen
import com.example.pricelist.ui.LoginScreen
import com.example.pricelist.ui.StockAlertsScreen
import com.example.pricelist.util.AuthSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions

const val ROUTE_BROCHURES = "brochures"
const val ROUTE_ADMIN = "admin"
const val ROUTE_ATTENDANCE_GATE = "attendance_gate"

@Composable
fun AppNavHost(
    startStockAlerts: Boolean = false,
    startAttendance: Boolean = false,
    attendanceRequest: Int = 0,
    stockAlertsRequest: Int = 0,
    highlightMasterCode: String? = null,
    startRoute: String? = null,
    focusSearch: Boolean = false
) {
    val navController = rememberNavController()
    val auth = FirebaseAuth.getInstance()
    val appContext = LocalContext.current
    val finishIfRoot: () -> Unit = { (appContext as? Activity)?.finish() }

    // Automatic Blacklist Check
    DisposableEffect(auth.currentUser) {
        val user = auth.currentUser
        var listener: com.google.firebase.firestore.ListenerRegistration? = null
        
        if (user != null) {
            listener = FirebaseFirestore.getInstance().collection("users")
                .document(user.uid)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot != null && snapshot.exists()) {
                        val whitelisted = snapshot.getBoolean("whitelisted") ?: true
                        if (!whitelisted) {
                            auth.signOut()
                            // Aggressively clear Google Sign In cache
                            val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                            val gClient = GoogleSignIn.getClient(navController.context, gso)
                            gClient.revokeAccess().addOnCompleteListener {
                                gClient.signOut()
                            }
                            
                            navController.navigate("login") {
                                popUpTo(0) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                }
        }
        
        onDispose {
            listener?.remove()
        }
    }
    val startRoutePath = startRoute?.substringBefore("?")?.takeIf { it.isNotBlank() }
    val initialAdminTab = startRoute
        ?.takeIf { it.startsWith("$ROUTE_ADMIN?tab=") }
        ?.substringAfter("tab=")
        ?.substringBefore("&")
        ?.toIntOrNull()

    val startDestination = when {
        auth.currentUser == null -> "login"
        startStockAlerts -> "stock_alerts"
        startAttendance -> ROUTE_ATTENDANCE_GATE
        startRoutePath != null -> startRoutePath
        else -> "home"
    }

    // Handle notification taps while the activity is already alive.
    LaunchedEffect(attendanceRequest) {
        if (attendanceRequest > 0) {
            navController.navigate(ROUTE_ATTENDANCE_GATE) {
                popUpTo("home")
                launchSingleTop = true
            }
        }
    }
    LaunchedEffect(stockAlertsRequest) {
        if (stockAlertsRequest > 0) {
            navController.navigate("stock_alerts") { launchSingleTop = true }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(ROUTE_ATTENDANCE_GATE) {
            val currentUser = FirebaseAuth.getInstance().currentUser
            var checking by remember { mutableStateOf(true) }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (checking) {
                    CircularProgressIndicator()
                }
            }

            LaunchedEffect(currentUser?.uid) {
                if (currentUser == null) {
                    navController.navigate("login") {
                        popUpTo(ROUTE_ATTENDANCE_GATE) { inclusive = true }
                    }
                    return@LaunchedEffect
                }
                val isAdmin = AuthSession.isAdmin(currentUser)
                checking = false
                navController.navigate(if (isAdmin) "$ROUTE_ADMIN?tab=1" else "home") {
                    popUpTo(ROUTE_ATTENDANCE_GATE) { inclusive = true }
                }
            }
        }
        composable("login") {
            LoginScreen(
                navController = navController,
                onLoggedIn = {
                    appContext.startActivity(Intent(appContext, HomeActivity::class.java))
                    finishIfRoot()
                }
            )
        }
        composable("home?highlightMasterCode={highlightMasterCode}",
            arguments = listOf(
                navArgument("highlightMasterCode") {
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val routeHighlight = backStackEntry.arguments?.getString("highlightMasterCode")
            HomeScreen(
                navController = navController,
                highlightMasterCode = routeHighlight ?: highlightMasterCode,
                focusSearch = focusSearch && routeHighlight.isNullOrBlank() &&
                    startRoute.isNullOrBlank()
            )
        }
        composable("stock_alerts") {
            StockAlertsScreen(onBack = { masterCode ->
                if (masterCode != null) {
                    navController.navigate("home?highlightMasterCode=${Uri.encode(masterCode)}") {
                        popUpTo("stock_alerts") { inclusive = true }
                    }
                } else if (!navController.popBackStack()) {
                    finishIfRoot()
                }
            })
        }
        composable(
            "$ROUTE_ADMIN?tab={tab}",
            arguments = listOf(
                navArgument("tab") {
                    nullable = true
                    defaultValue = "0"
                }
            )
        ) { backStackEntry ->
            val tabStr = backStackEntry.arguments?.getString("tab")
            val initialTab = tabStr?.toIntOrNull() ?: initialAdminTab ?: 0
            AdminScreen(
                onBack = { if (!navController.popBackStack()) finishIfRoot() },
                initialTab = initialTab
            )
        }
        composable(ROUTE_ADMIN) {
            AdminScreen(
                onBack = { if (!navController.popBackStack()) finishIfRoot() },
                initialTab = initialAdminTab ?: 0
            )
        }
        addBrochureRoute(navController, finishIfRoot)
    }
}

fun NavGraphBuilder.addBrochureRoute(
    nav: NavController,
    onBackAtRoot: () -> Unit = {}
) {
    composable(ROUTE_BROCHURES) {
        BrochureScreen(onBack = { if (!nav.popBackStack()) onBackAtRoot() })
    }
}
