package com.example.pricelist.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import com.example.pricelist.BuildConfig
import com.example.pricelist.ROUTE_ADMIN
import com.example.pricelist.data.ItemEntity
import com.example.pricelist.util.AnalyticsManager
import com.example.pricelist.util.AppUpdateInfo
import com.example.pricelist.util.AppUpdateManager
import com.example.pricelist.util.AppPrefs
import com.example.pricelist.util.DailySyncScheduler
import com.example.pricelist.util.NotificationPermissionUtil
import com.example.pricelist.util.StockAlertStore
import com.example.pricelist.util.StockChangeChecker
import com.example.pricelist.viewmodel.ItemViewModel
import com.example.pricelist.viewmodel.ItemViewModelFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.ktx.Firebase
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.ktx.storage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

const val ROUTE_BROCHURES = "brochures"
private const val ADMIN_EMAIL = "gokulav2@gmail.com"
// Header items (search/filter block + sync prompt block) that precede the item list.
private const val HOME_ITEMS_START_INDEX = 2

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    navController: NavController,
    highlightMasterCode: String? = null,
    focusSearch: Boolean = false
) {
    val context = LocalContext.current
    val viewModel: ItemViewModel = viewModel(factory = ItemViewModelFactory(context))
    val items by viewModel.itemsFlow.collectAsState()
    val query by viewModel.query.collectAsState()
    val user = FirebaseAuth.getInstance().currentUser
    var selectedItem by remember { mutableStateOf<ItemEntity?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val firstSyncDone = remember { mutableStateOf(AppPrefs.isFirstSyncDone(context)) }
    val lastSync = remember { AppPrefs.getLastSyncTime(context) }
    var syncing by remember { mutableStateOf(false) }
    var showUpdatePrompt by remember { mutableStateOf(false) }
    var newStockAvailable by remember { mutableStateOf(false) }
    var syncErrorMessage by remember { mutableStateOf<String?>(null) }
    var isAdmin by remember(user?.uid) {
        mutableStateOf(user?.email.equals(ADMIN_EMAIL, ignoreCase = true))
    }
    var showMultiplePrices by remember { mutableStateOf(AppPrefs.isShowMultiplePricesEnabled(context)) }
    var showPurchasePrice by remember { mutableStateOf(AppPrefs.isShowPurchasePriceEnabled(context)) }
    var showStock by remember { mutableStateOf(AppPrefs.isShowStockEnabled(context)) }

    val groups = remember(items) {
        items.map { it.Group }
            .distinct()
            .filter { it.isNotBlank() && it != "General" }
            .sorted()
    }
    var selectedGroup by remember { mutableStateOf<String?>(null) }

    val filteredItems = remember(items, selectedGroup) {
        if (selectedGroup == null) items else items.filter { it.Group == selectedGroup }
    }

    // Stock checker reference
    val stockChecker = remember { StockChangeChecker(context) }

    LaunchedEffect(Unit) {
        // Fix for old users: If upgrading to the Groups version, reset sync time
        // to force a one-time full metadata fetch so Groups are populated.
        if (!AppPrefs.isSchemaMigrationDone(context)) {
            AppPrefs.setLastSyncTime(context, 0L)
            AppPrefs.setSchemaMigrationDone(context, true)
            // If they already have data, we want to prompt them to sync or auto-sync
            if (AppPrefs.isFirstSyncDone(context)) {
                showUpdatePrompt = true
            }
        }
    }

    // 🔔 Get MasterCodes with stock alerts
    val alertMasterCodes = remember {
        StockAlertStore.getAlerts(context)
            .filter { it.delta > 0 }
            .map { it.masterCode }
    }
//    Log.d("HomeScreen", "Alert MasterCodes: $alertMasterCodes")

    // For scrolling/highlighting
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    // --- Scroll to Top Button State ---
    val showScrollToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 10 }
    }

    var hasAutoScrolled by remember(highlightMasterCode) { mutableStateOf(false) }
    var hasRequestedSearchFocus by remember(focusSearch) { mutableStateOf(false) }
    // Remove animation state
    var redrawTrigger by remember { mutableIntStateOf(0) }
    // Auto-sync guard to avoid multiple automatic sync attempts
    var autoSyncStarted by remember { mutableStateOf(false) }

    LaunchedEffect(highlightMasterCode, filteredItems) {
        val code = highlightMasterCode ?: return@LaunchedEffect
        if (hasAutoScrolled) return@LaunchedEffect
        val idx = filteredItems.indexOfFirst { it.MasterCode == code }
        if (idx < 0) return@LaunchedEffect
        val targetIndex = idx + HOME_ITEMS_START_INDEX
        snapshotFlow { listState.layoutInfo.totalItemsCount }
            .first { it > targetIndex }
        listState.animateScrollToItem(targetIndex)
        hasAutoScrolled = true
    }

    LaunchedEffect(focusSearch) {
        if (focusSearch && !hasRequestedSearchFocus) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { it > 0 }
            runCatching { searchFocusRequester.requestFocus() }
                .onSuccess {
                    withFrameNanos { }
                    keyboardController?.show()
                    hasRequestedSearchFocus = true
                }
        }
    }

    LaunchedEffect(Unit) {
        if (firstSyncDone.value) {
            val serverUpdatedAt = viewModel.getLastServerUpdateTimestamp()
            if (serverUpdatedAt > lastSync) {
                showUpdatePrompt = true
            }
        }
    }

    LaunchedEffect(user?.uid) {
        val uid = user?.uid ?: return@LaunchedEffect
        FirebaseFirestore.getInstance()
            .collection("users")
            .document(uid)
            .get()
            .addOnSuccessListener { snap ->
                isAdmin = snap.getBoolean("isAdmin") == true ||
                    snap.getString("role") == "administrator" ||
                    user.email.equals(ADMIN_EMAIL, ignoreCase = true)
            }
            .addOnFailureListener {
                isAdmin = user.email.equals(ADMIN_EMAIL, ignoreCase = true)
            }
    }

    // If first sync hasn't been done yet, start automatic sync once after login
    LaunchedEffect(items) {
        // If local DB is empty after login, attempt one auto-sync (covers cases where DB was wiped but AppPrefs says first sync done)
        if (!autoSyncStarted && items.isEmpty()) {
            autoSyncStarted = true
            syncing = true
            viewModel.syncNow(context, isAdmin) { success, errorMessage ->
                syncing = false
                if (success) {
                    // Persist first-sync and last sync time so the UI won't prompt again
                    AppPrefs.setFirstSyncDone(context, true)
                    AppPrefs.setLastSyncTime(context, System.currentTimeMillis())
                    firstSyncDone.value = true
                    syncErrorMessage = null
                } else {
                    // Sync failed — show a small toast so user knows
                    syncErrorMessage = errorMessage ?: "Auto-sync failed. Tap Sync from Firestore to retry."
                    Log.w("HomeScreen", "Auto-sync failed; items still empty. $errorMessage")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Welcome, ${user?.displayName ?: "Guest"}")
                },
                actions = {
                    IconButton(onClick = { showMenu = !showMenu }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Download Brochures") },
                            onClick = {
                                AnalyticsManager.logButtonClick("menu_brochures")
                                showMenu = false
                                navController.navigate(ROUTE_BROCHURES)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("View Stock Alerts") },
                            onClick = {
                                AnalyticsManager.logButtonClick("menu_stock_alerts")
                                showMenu = false
                                navController.navigate("stock_alerts")
                            }
                        )
                        if (isAdmin) {
                            DropdownMenuItem(
                                text = { Text("Administrator") },
                                onClick = {
                                    AnalyticsManager.logButtonClick("menu_admin")
                                    showMenu = false
                                    navController.navigate(ROUTE_ADMIN)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Sync Status") },
                                onClick = {
                                    AnalyticsManager.logButtonClick("menu_sync_status")
                                    showMenu = false
                                    navController.navigate("$ROUTE_ADMIN?tab=3")
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            onClick = {
                                AnalyticsManager.logButtonClick("menu_settings")
                                showMenu = false
                                showSettings = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Sign out") },
                            onClick = {
                                AnalyticsManager.logButtonClick("menu_signout")
                                FirebaseAuth.getInstance().signOut()
                                navController.navigate("login") {
                                    popUpTo("home") { inclusive = true }
                                }
                            }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            viewModel.onSearchChanged(it)
                            AnalyticsManager.logSearch(it)
                        },
                        label = { Text("Search items…") },
                        trailingIcon = if (query.isNotEmpty()) {
                            @Composable {
                                IconButton(onClick = { viewModel.onSearchChanged("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester)
                    )

                    if (groups.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = selectedGroup == null,
                                onClick = { selectedGroup = null },
                                label = { Text("All Items") },
                                leadingIcon = if (selectedGroup == null) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )

                            groups.forEach { groupName ->
                                FilterChip(
                                    selected = selectedGroup == groupName,
                                    onClick = { selectedGroup = groupName },
                                    label = { Text(groupName) },
                                    leadingIcon = if (selectedGroup == groupName) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }

                    if (selectedGroup != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Showing category: $selectedGroup",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "${filteredItems.size} items",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    syncErrorMessage?.let { msg ->
                        Spacer(Modifier.height(6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                item {
                    val isSearching = query.isNotBlank()

                            if (!firstSyncDone.value && !isSearching && items.isEmpty()) {
                        if (syncing) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                        } else {
                            Button(
                                onClick = {
                                    syncing = true
                                    viewModel.syncNow(context, isAdmin) { success, errorMessage ->
                                        syncing = false
                                        if (success) {
                                            AppPrefs.setFirstSyncDone(context, true)
                                            AppPrefs.setLastSyncTime(context, System.currentTimeMillis())
                                            firstSyncDone.value = true
                                            syncErrorMessage = null
                                        } else {
                                            syncErrorMessage = errorMessage ?: "Sync failed. Check logs and retry."
                                            Log.w("HomeScreen", "Manual sync failed via button. $errorMessage")
                                        }
                                 }
                                 },
                                 enabled = !syncing,
                                 shape = RoundedCornerShape(8.dp),
                                 colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                             ) {
                                 Text("Sync from Firestore")
                             }
                            Spacer(Modifier.height(8.dp))
                        }
                    } else if (showUpdatePrompt || newStockAvailable) {
                        Column {
                            if (showUpdatePrompt) {
                                OutlinedButton(
                                    onClick = {
                                        syncing = true
                                        viewModel.syncNow(context, isAdmin) { success, errorMessage ->
                                            syncing = false
                                            if (success) {
                                                showUpdatePrompt = false
                                                syncErrorMessage = null
                                            } else {
                                                syncErrorMessage = errorMessage ?: "Sync failed. Check logs and retry."
                                            }

                                            // Also check for stock changes after sync
                                            if (success && NotificationPermissionUtil.checkNotificationPermission(context)) {
                                                stockChecker.checkForNewStock { _ ->
                                                    newStockAvailable = false
                                                }
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("New update available – Sync now?")
                                }
                            }

                            if (newStockAvailable && !showUpdatePrompt) {
                                Spacer(Modifier.height(8.dp))
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "New stock items have been added",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                items(filteredItems, key = { it.MasterCode }) { item ->
                    val highlight = highlightMasterCode != null && item.MasterCode == highlightMasterCode
                    // Remove animation parameter and use redraw trigger to force recomposition
                    ItemCard(
                        item = item,
                        hasStockAlert = alertMasterCodes.contains(item.MasterCode),
                        highlight = highlight,
                        redrawTrigger = redrawTrigger,
                        showMultiplePrices = showMultiplePrices && isAdmin,
                        showPurchasePrice = showPurchasePrice && isAdmin,
                        showStock = showStock,
                        onImageClick = { selectedItem = it }
                    )
                }

                if (filteredItems.isEmpty() && (query.isNotBlank() || selectedGroup != null)) {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No items found matching filter.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = {
                                        viewModel.onSearchChanged("")
                                        selectedGroup = null
                                    }
                                ) {
                                    Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Reset Search & Filters")
                                }
                            }
                        }
                    }
                }
            }
            // --- Floating Scroll to Top Button ---
            if (showScrollToTop) {
                FloatingActionButton(
                    onClick = {
                        coroutineScope.launch {
                            listState.animateScrollToItem(0)
                            // Trigger card redraw by incrementing the counter
                            redrawTrigger++
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(24.dp),
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowUpward,
                        contentDescription = "Scroll to Top",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            isAdmin = isAdmin,
            showMultiplePrices = showMultiplePrices,
            onMultiplePricesChange = {
                showMultiplePrices = it
                AppPrefs.setShowMultiplePricesEnabled(context, it)
            },
            showPurchasePrice = showPurchasePrice,
            onPurchasePriceChange = {
                showPurchasePrice = it
                AppPrefs.setShowPurchasePriceEnabled(context, it)
            },
            showStock = showStock,
            onStockChange = {
                showStock = it
                AppPrefs.setShowStockEnabled(context, it)
            },
            onDismiss = { showSettings = false }
        )
    }

    selectedItem?.let { item ->
        val imageFile = File(context.filesDir, "images/${item.MasterCode}${item.imageExt}")
        if (item.imageYes && imageFile.exists()) {
            ImageZoomDialog(
                file = imageFile,
                itemName = item.Name,
                imageW = item.imageW,
                imageH = item.imageH
            ) {
                selectedItem = null
            }
        }
    }
}

@Composable
fun SettingsDialog(
    isAdmin: Boolean,
    showMultiplePrices: Boolean,
    onMultiplePricesChange: (Boolean) -> Unit,
    showPurchasePrice: Boolean,
    onPurchasePriceChange: (Boolean) -> Unit,
    showStock: Boolean,
    onStockChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    val busy = checking || downloading

    // Daily sync / attendance scheduling settings
    var dailySyncEnabled by remember { mutableStateOf(AppPrefs.isDailySyncEnabled(context)) }
    var morningHour by remember { mutableIntStateOf(AppPrefs.getMorningSyncHour(context)) }
    var morningMinute by remember { mutableIntStateOf(AppPrefs.getMorningSyncMinute(context)) }
    var attendanceCheckEnabled by remember { mutableStateOf(AppPrefs.isAttendanceCheckEnabled(context)) }
    var attendanceHour by remember { mutableIntStateOf(AppPrefs.getAttendanceCheckHour(context)) }
    var attendanceMinute by remember { mutableIntStateOf(AppPrefs.getAttendanceCheckMinute(context)) }
    var showMorningTimePicker by remember { mutableStateOf(false) }
    var showAttendanceTimePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!busy) onDismiss()
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Close")
            }
        },
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium
                )

                HorizontalDivider()

                if (isAdmin) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onMultiplePricesChange(!showMultiplePrices) }
                    ) {
                        Text("Show multiple prices", modifier = Modifier.weight(1f))
                        Switch(checked = showMultiplePrices, onCheckedChange = onMultiplePricesChange)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onPurchasePriceChange(!showPurchasePrice) }
                    ) {
                        Text("Show purchase price", modifier = Modifier.weight(1f))
                        Switch(checked = showPurchasePrice, onCheckedChange = onPurchasePriceChange)
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { onStockChange(!showStock) }
                ) {
                    Text("Show stock", modifier = Modifier.weight(1f))
                    Switch(checked = showStock, onCheckedChange = onStockChange)
                }

                HorizontalDivider()

                Text(
                    text = "Automatic daily sync",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        val newValue = !dailySyncEnabled
                        dailySyncEnabled = newValue
                        AppPrefs.setDailySyncEnabled(context, newValue)
                        DailySyncScheduler.scheduleMorningSync(context)
                    }
                ) {
                    Text("Morning auto-sync", modifier = Modifier.weight(1f))
                    Switch(
                        checked = dailySyncEnabled,
                        onCheckedChange = { newValue ->
                            dailySyncEnabled = newValue
                            AppPrefs.setDailySyncEnabled(context, newValue)
                            DailySyncScheduler.scheduleMorningSync(context)
                        }
                    )
                }

                if (dailySyncEnabled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { showMorningTimePicker = true }
                    ) {
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Sync time", modifier = Modifier.weight(1f))
                        Text(
                            DailySyncScheduler.formatTime(morningHour, morningMinute),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (isAdmin) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            val newValue = !attendanceCheckEnabled
                            attendanceCheckEnabled = newValue
                            AppPrefs.setAttendanceCheckEnabled(context, newValue)
                            DailySyncScheduler.scheduleAttendanceCheck(context)
                        }
                    ) {
                        Text("Attendance check", modifier = Modifier.weight(1f))
                        Switch(
                            checked = attendanceCheckEnabled,
                            onCheckedChange = { newValue ->
                                attendanceCheckEnabled = newValue
                                AppPrefs.setAttendanceCheckEnabled(context, newValue)
                                DailySyncScheduler.scheduleAttendanceCheck(context)
                            }
                        )
                    }

                    if (attendanceCheckEnabled) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { showAttendanceTimePicker = true }
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Attendance time", modifier = Modifier.weight(1f))
                            Text(
                                DailySyncScheduler.formatTime(attendanceHour, attendanceMinute),
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Text(
                    text = if (isAdmin) {
                        "Downloads latest item updates, stock changes and attendance every day in the background. Requires internet."
                    } else {
                        "Downloads latest item updates and stock changes every day in the background. Requires internet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider()

                Button(
                    onClick = {
                        checking = true
                        updateInfo = null
                        statusText = "Checking GitHub releases..."
                        coroutineScope.launch {
                            try {
                                val update = AppUpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
                                updateInfo = update
                                statusText = if (update == null) {
                                    "You are already on the latest version."
                                } else {
                                    "Version ${update.versionName} is available."
                                }
                            } catch (e: Exception) {
                                Log.e("SettingsDialog", "Update check failed", e)
                                statusText = "Update check failed: ${e.message ?: "Unknown error"}"
                            } finally {
                                checking = false
                            }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (checking) "Checking..." else "Check for new updates")
                }

                updateInfo?.let { update ->
                    OutlinedButton(
                        onClick = {
                            if (!AppUpdateManager.canInstallPackages(context)) {
                                statusText = "Allow installs from this app, then return and tap Download and install again."
                                AppUpdateManager.openInstallPermissionSettings(context)
                                return@OutlinedButton
                            }

                            downloading = true
                            statusText = "Downloading version ${update.versionName}..."
                            coroutineScope.launch {
                                try {
                                    val apk = AppUpdateManager.downloadApk(context, update)
                                    statusText = "Download complete. Confirm installation when prompted."
                                    AppUpdateManager.installApk(context, apk)
                                } catch (e: Exception) {
                                    Log.e("SettingsDialog", "Update download/install failed", e)
                                    statusText = "Update failed: ${e.message ?: "Unknown error"}"
                                } finally {
                                    downloading = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (downloading) "Downloading..." else "Download and install")
                    }
                }

                statusText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (it.contains("failed", ignoreCase = true)) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    )

    // Morning time picker dialog
    if (showMorningTimePicker) {
        TimePickerDialog(
            hour = morningHour,
            minute = morningMinute,
            onTimeSelected = { hour, minute ->
                morningHour = hour
                morningMinute = minute
                AppPrefs.setMorningSyncTime(context, hour, minute)
                // Reschedule daily sync with the new time
                DailySyncScheduler.scheduleDailySync(context, hour, minute)
            },
            onDismiss = { showMorningTimePicker = false }
        )
    }

    // Attendance time picker dialog (admin only)
    if (isAdmin && showAttendanceTimePicker) {
        TimePickerDialog(
            hour = attendanceHour,
            minute = attendanceMinute,
            onTimeSelected = { hour, minute ->
                attendanceHour = hour
                attendanceMinute = minute
                AppPrefs.setAttendanceCheckTime(context, hour, minute)
                // Reschedule attendance check with the new time
                DailySyncScheduler.scheduleAttendanceCheck(context, hour, minute)
            },
            onDismiss = { showAttendanceTimePicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
    hour: Int,
    minute: Int,
    onTimeSelected: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = hour,
        initialMinute = minute,
        is24Hour = false
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select time") },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onTimeSelected(state.hour, state.minute)
                onDismiss()
            }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemCard(
    item: ItemEntity,
    hasStockAlert: Boolean = false,
    highlight: Boolean = false,
    redrawTrigger: Int = 0,
    showMultiplePrices: Boolean = false,
    showPurchasePrice: Boolean = false,
    showStock: Boolean = false,
    onImageClick: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    val localFile = remember(item.MasterCode, item.imageExt) {
        File(context.filesDir, "images/${item.MasterCode}${item.imageExt}")
    }
    val imagePath = remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(item.MasterCode, item.imageExt, item.imageYes) {
        imagePath.value = null
        isLoading = false

        if (item.imageYes) {
            if (localFile.exists()) {
                imagePath.value = localFile.absolutePath
            } else {
                isLoading = true
                try {
                    val storageRef = Firebase.storage.reference.child("${item.MasterCode}${item.imageExt}")
                    storageRef.getFile(localFile).await()
                    imagePath.value = localFile.absolutePath
                } catch (e: Exception) {
                    Log.e("ImageLoad", "Failed to download image for ${item.Code}", e)
                } finally {
                    isLoading = false
                }
            }
        }
    }

    // Determine the target color based on state and animation
    val targetColor = if (highlight) Color(0xFFB3E5FC) else Color.Unspecified

    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 1000),
        label = "cardHighlightAnimation"
    )

    var showTaxBreakdown by remember(item.MasterCode) { mutableStateOf(false) }
    var showUnitPriceDialog by remember(item.MasterCode) { mutableStateOf(false) }
    val taxPercent = item.TaxPercent
    val discountPercent = item.DiscPercent
    val basePrice = item.PRICE3
    
    // Total price = SalePrice - Discount% + Tax%
    val discountAmount = basePrice * (discountPercent / 100.0)
    val priceAfterDiscount = basePrice - discountAmount
    val taxAmount = priceAfterDiscount * (taxPercent / 100.0)
    val totalPrice = priceAfterDiscount + taxAmount
    
    val salePriceFormatted = formatAmount(basePrice)
    val discountAmountFormatted = formatAmount(discountAmount)
    val taxPriceFormatted = formatAmount(taxAmount)
    val totalPriceFormatted = formatAmount(totalPrice)

    // Use redrawTrigger to avoid it being reported as unused; no-op side effect
    LaunchedEffect(redrawTrigger) { /* no-op: used to trigger recomposition */ }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { /* Handled by internal components or can be used for secondary action */ },
                onLongClick = {
                    AnalyticsManager.logButtonClick("item_share_longpress")
                    shareItem(context, item)
                }
            ),
        shape = RoundedCornerShape(10.dp),
        elevation = CardDefaults.cardElevation(3.dp),
        colors = CardDefaults.cardColors(containerColor = animatedColor)
    ) {
        Row(
            modifier = Modifier
                .padding(10.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            if (item.imageYes) {
                Box(
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(64.dp)
                        .clickable(enabled = imagePath.value != null) {
                            onImageClick(item)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (imagePath.value != null) {
                        AsyncImage(
                            model = File(imagePath.value!!),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = "Image loading",
                                tint = Color.Gray,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    // Full Item Name
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = item.Name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (hasStockAlert) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Stock update",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .padding(start = 4.dp)
                            )
                        }
                    }

                    // Prominent Price & GST Badge
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "₹$salePriceFormatted",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (showTaxBreakdown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                            tonalElevation = 1.dp,
                            modifier = Modifier.clickable { showTaxBreakdown = !showTaxBreakdown }
                        ) {
                            Text(
                                text = "GST ${formatAmount(taxPercent)}%",
                                color = if (showTaxBreakdown) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (showMultiplePrices) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Tier A: ₹${formatAmount(item.PriceA)}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text("Tier B: ₹${formatAmount(item.PriceB)}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text("Tier C: ₹${formatAmount(item.PriceC)}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                }

                if (showPurchasePrice) {
                    Text(
                        text = "Purchase: ₹${formatAmount(item.PurchasePrice)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (showStock) {
                    Text(
                        text = "Stock: ${formatAmount(item.Stock)} ${item.Unit}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.Stock > 0) Color(0xFF2E7D32) else Color.Red,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Code: ${item.Code}${if (item.Unit.isNotBlank()) " | Unit: ${item.Unit}" else ""}${if (item.MRP > 0) " | MRP: ₹${formatAmount(item.MRP)}" else ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (item.DiscPercent != 0.0) {
                        DiscountBadge(item.DiscPercent)
                    }
                }

                if (showTaxBreakdown) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PriceBreakdownText("Sale", "₹$salePriceFormatted", Modifier.weight(1f))
                                if (discountPercent > 0) {
                                    PriceBreakdownText("Disc (${formatAmount(discountPercent)}%)", "-₹$discountAmountFormatted", Modifier.weight(1f))
                                }
                                PriceBreakdownText("GST (${formatAmount(taxPercent)}%)", "₹$taxPriceFormatted", Modifier.weight(1f))
                            }
                            
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 6.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                            )
                            
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        "Total Payable",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    IconButton(
                                        onClick = { showUnitPriceDialog = true },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Calculate,
                                            contentDescription = "Calculate Unit Price",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "₹$totalPriceFormatted",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { showUnitPriceDialog = true }
                                )
                            }
                            Text(
                                "Tap 🧮 or price to calculate unit/bulk price",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.align(Alignment.End)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUnitPriceDialog) {
        UnitPriceDialog(
            itemName = item.Name,
            totalPrice = totalPrice,
            onDismiss = { showUnitPriceDialog = false }
        )
    }
}

@Composable
private fun PriceBreakdownText(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    emphasize: Boolean = false,
    helper: String? = null
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.Medium
        )
        helper?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun UnitPriceDialog(
    itemName: String,
    totalPrice: Double,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("3") }
    var operation by remember { mutableStateOf(UnitPriceOperation.Divide) }
    val factor = input.toDoubleOrNull()
    val result = when {
        factor == null || factor == 0.0 -> null
        operation == UnitPriceOperation.Divide -> totalPrice / factor
        else -> totalPrice * factor
    }
    val totalPriceFormatted = formatAmount(totalPrice)
    val resultFormatted = result?.let { formatAmount(it) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
        title = { Text(itemName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Tax incl. price: ₹$totalPriceFormatted",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = operation == UnitPriceOperation.Divide,
                        onClick = { operation = UnitPriceOperation.Divide },
                        label = { Text("Divide") }
                    )
                    FilterChip(
                        selected = operation == UnitPriceOperation.Multiply,
                        onClick = { operation = UnitPriceOperation.Multiply },
                        label = { Text("Multiply") }
                    )
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { value ->
                        input = value.filter { it.isDigit() || it == '.' }
                    },
                    label = { Text("Value") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (operation == UnitPriceOperation.Divide) "Unit price" else "Calculated price",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = resultFormatted?.let { "₹$it" } ?: "Enter a valid value",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    )
}

private enum class UnitPriceOperation {
    Divide,
    Multiply
}

@Composable
fun DiscountBadge(percent: Double) {
    Surface(
        shape = CircleShape,
        color = Color(0xFFE53935),
        shadowElevation = 4.dp,
        modifier = Modifier.padding(top = 6.dp)
    ) {
        Text(
            text = "DISCOUNT ${formatAmount(percent)}%",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private fun formatAmount(value: Double): String {
    val symbols = DecimalFormatSymbols(Locale.US)
    val df = DecimalFormat("#.##", symbols)
    return df.format(value)
}

@Composable
fun ImageZoomDialog(
    file: File,
    itemName: String,
    imageW: Int,
    imageH: Int,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val aspectRatio = imageW.toFloat() / imageH.coerceAtLeast(1)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        title = null,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .clipToBounds()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offsetX += pan.x
                                offsetY += pan.y
                            }
                        }
                ) {
                    Image(
                        painter = rememberAsyncImagePainter(model = file),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Text(
                    text = itemName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    )
}

private fun shareItem(context: Context, item: ItemEntity) {
    val taxPercent = item.TaxPercent
    val discountPercent = item.DiscPercent
    val basePrice = item.PRICE3

    val discountAmount = basePrice * (discountPercent / 100.0)
    val priceAfterDiscount = basePrice - discountAmount
    val taxAmount = priceAfterDiscount * (taxPercent / 100.0)
    val totalPrice = priceAfterDiscount + taxAmount

    val shareText = """
        *${item.Name}*
        Unit: ${item.Unit}
        Price: ₹${formatAmount(totalPrice)} (Incl. GST)
    """.trimIndent()

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText)
    }

    val imageFile = File(context.filesDir, "images/${item.MasterCode}${item.imageExt}")
    if (item.imageYes && imageFile.exists()) {
        try {
            val imageUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                imageFile
            )
            intent.type = "image/*"
            intent.putExtra(Intent.EXTRA_STREAM, imageUri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
            Log.e("ShareItem", "Failed to get URI for file", e)
        }
    }

    context.startActivity(Intent.createChooser(intent, "Share Item via"))
}

// 🔻 Firebase brochure listing and download
fun loadBrochures(onComplete: (List<String>) -> Unit) {
    FirebaseStorage.getInstance().reference.child("brochures/")
        .listAll()
        .addOnSuccessListener { list ->
            val names = list.items.map { it.name }
            onComplete(names)
        }
        .addOnFailureListener { onComplete(emptyList()) }
}

fun downloadPdf(filename: String, context: Context, onComplete: () -> Unit) {
    val storageRef = FirebaseStorage.getInstance().reference.child("brochures/$filename")
    val localFile = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), filename)

    storageRef.getFile(localFile)
        .addOnSuccessListener {
            Toast.makeText(context, "Downloaded to: ${localFile.path}", Toast.LENGTH_LONG).show()
            onComplete()
        }
        .addOnFailureListener {
            Toast.makeText(context, "Download failed: ${it.message}", Toast.LENGTH_LONG).show()
            onComplete()
        }
}