package com.hissab.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.hissab.app.data.*
import com.hissab.app.ui.screens.*
import com.hissab.app.ui.theme.HissabTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {

    private var deepLinkTripCode by mutableStateOf<String?>(null)
    private var openExpenseIdFromNotif by mutableStateOf<String?>(null)
    private var openTripCodeFromNotif by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationHelper.ensureChannel(this)
        if (savedInstanceState == null) {
            BillReceiptParser.cleanupTempScans(this)
            val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (!fromRecents) handleIncomingIntent(intent)
        }

        setContent {
            HissabRoot(
                incomingTripCode = deepLinkTripCode,
                onConsumedTripCode = { deepLinkTripCode = null },
                incomingExpenseId = openExpenseIdFromNotif,
                incomingNotifTripCode = openTripCodeFromNotif,
                onConsumedExpenseId = {
                    openExpenseIdFromNotif = null
                    openTripCodeFromNotif = null
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!fromRecents) handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val data = intent.data
            if (data != null && data.scheme == "hissab" && data.host == "join" && data.pathSegments.size == 1) {
                val uriTrip = cleanTripCode(data.pathSegments.first())
                if (uriTrip.isNotBlank()) {
                    deepLinkTripCode = uriTrip
                }
            }
        }
        val expId = intent?.getStringExtra(NotificationHelper.EXTRA_EXPENSE_ID)
        if (!expId.isNullOrBlank()) {
            openExpenseIdFromNotif = expId
            openTripCodeFromNotif = intent.getStringExtra(NotificationHelper.EXTRA_TRIP_CODE)?.let { cleanTripCode(it) }?.ifBlank { null }
        }
    }
}

private enum class HissabTab(val label: String, val icon: ImageVector) {
    EXPENSES("Expenses", Icons.Rounded.ReceiptLong),
    SETTLE("Settle Up", Icons.Rounded.AccountBalanceWallet),
    LEND("Lend", Icons.Rounded.Handshake),
    TRIP("Trip", Icons.Rounded.Group)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HissabRoot(
    incomingTripCode: String?,
    onConsumedTripCode: () -> Unit,
    incomingExpenseId: String?,
    incomingNotifTripCode: String?,
    onConsumedExpenseId: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localStore = remember { HissabLocalStore(context) }
    val syncManager = remember { FirebaseSyncManager() }
    val snackbarHostState = remember { SnackbarHostState() }

    val initial = remember { localStore.load() }
    var isDarkTheme by remember { mutableStateOf(initial.isDarkTheme) }
    var myUid by remember { mutableStateOf(initial.myUid) }
    var myName by remember { mutableStateOf(initial.myName) }
    var tripCode by remember { mutableStateOf(initial.tripCode) }
    var tripName by remember { mutableStateOf(initial.tripName) }

    val members = remember {
        mutableStateListOf<Member>().apply {
            addAll(initial.members)
            if (none { it.uid == initial.myUid }) {
                add(0, Member(initial.myUid, initial.myName))
            }
        }
    }
    val expenses = remember { mutableStateListOf<Expense>().apply { addAll(initial.expenses) } }
    val microLoans = remember { mutableStateListOf<MicroLoan>().apply { addAll(initial.microLoans) } }
    val notifiedIds = remember { mutableStateListOf<String>().apply { addAll(initial.notifiedExpenseIds) } }

    val backfilledKeys = remember { mutableStateListOf<String>().apply { addAll(initial.backfilledKeys) } }
    var notifPermissionAsked by remember { mutableStateOf(initial.notifPermissionAsked) }
    var pendingDeepLinkSwitch by remember { mutableStateOf<String?>(null) }
    var activeScanJob by remember { mutableStateOf<Job?>(null) }
    val pendingLocalFriendUids = remember { mutableStateListOf<String>() }

    var syncStatus by remember { mutableStateOf(SyncStatus.OFFLINE) }
    var syncHint by remember { mutableStateOf<String?>(null) }
    var syncReconnectNonce by remember { mutableIntStateOf(0) }

    var currentTab by remember { mutableStateOf(HissabTab.EXPENSES) }
    var showAddEditDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var pendingSave by remember { mutableStateOf<Expense?>(null) }
    var showWarningDialog by remember { mutableStateOf(false) }
    var activeDetailExpenseId by remember { mutableStateOf<String?>(null) }

    // Camera scan-only state
    // Saveable: must survive Android killing the app while the camera is in front
    var pendingScanCategory by rememberSaveable { mutableStateOf(ExpenseCategory.FOOD) }
    var pendingScanPath by rememberSaveable { mutableStateOf<String?>(null) }
    var isScanningBill by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scannedFoodPayload by remember { mutableStateOf<ParsedBillResult.FoodSuccess?>(null) }
    var scannedFuelPayload by remember { mutableStateOf<ParsedBillResult.FuelSuccess?>(null) }

    fun persistLocal() {
        localStore.save(
            LocalAppState(
                myUid = myUid,
                myName = myName,
                tripCode = tripCode,
                tripName = tripName,
                isDarkTheme = isDarkTheme,
                members = members.toList(),
                expenses = expenses.toList(),
                microLoans = microLoans.toList(),
                notifiedExpenseIds = notifiedIds.toSet(),
                backfilledKeys = backfilledKeys.toSet(),
                notifPermissionAsked = notifPermissionAsked
            )
        )
    }

    fun switchTrip(rawCode: String): Boolean {
        val code = cleanTripCode(rawCode)
        if (code.isEmpty() || code == tripCode) return false
        tripCode = code
        tripName = "Trip $code"
        expenses.clear()
        microLoans.clear()
        members.clear()
        members.add(Member(myUid, myName))
        pendingLocalFriendUids.clear()
        activeDetailExpenseId = null
        showAddEditDialog = false
        showWarningDialog = false
        editingExpense = null
        pendingSave = null
        persistLocal()
        return true
    }

    /** True once per trip and data type, to upload anything that never reached the cloud. */
    fun needsBackfill(kind: String): Boolean {
        val key = "$tripCode/$kind"
        if (key in backfilledKeys) return false
        backfilledKeys.add(key)
        return true
    }

    // Request notification permission once on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionAsked) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionAsked = true
                persistLocal()
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        localStore.lastError?.let { err ->
            snackbarHostState.showSnackbar(err)
        }
    }

    // Camera capture launcher (saves transiently to cacheDir/temp_scans, parsed & deleted immediately!)
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingScanPath?.let { File(it) }
        pendingScanPath = null
        if (!success || file == null) {
            file?.delete()
            return@rememberLauncherForActivityResult
        }
        showAddEditDialog = true
        isScanningBill = true
        scanError = null
        activeScanJob?.cancel()
        activeScanJob = scope.launch {
            val result = BillReceiptParser.parseAndDiscard(file, pendingScanCategory)
            isScanningBill = false
            when (result) {
                is ParsedBillResult.FoodSuccess -> {
                    scannedFoodPayload = result
                    snackbarHostState.showSnackbar("Food items scanned • photo deleted!")
                }
                is ParsedBillResult.FuelSuccess -> {
                    scannedFuelPayload = result
                    snackbarHostState.showSnackbar("Fuel amount scanned • photo deleted!")
                }
                is ParsedBillResult.Error -> {
                    scanError = result.message
                }
            }
        }
    }

    fun startCameraCapture(category: ExpenseCategory) {
        try {
            pendingScanCategory = category
            val target = BillReceiptParser.createTempScanTarget(context)
            pendingScanPath = target.file.absolutePath
            takePictureLauncher.launch(target.uri)
        } catch (e: Exception) {
            pendingScanPath?.let { File(it).delete() }
            pendingScanPath = null
            scanError = "Could not open camera (${e.localizedMessage ?: "error"})."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCameraCapture(pendingScanCategory)
        } else {
            scanError = "Camera permission denied. Allow camera access or add items manually."
        }
    }

    // Prompt user before switching trips from an invite deep link (prevents silent data wipe)
    LaunchedEffect(incomingTripCode) {
        if (incomingTripCode != null) {
            val cleaned = cleanTripCode(incomingTripCode)
            onConsumedTripCode()
            if (cleaned.isNotBlank() && cleaned != tripCode) {
                pendingDeepLinkSwitch = cleaned
            }
        }
    }

    // Handle opening specific Food bill from notification tap
    LaunchedEffect(incomingExpenseId, incomingNotifTripCode) {
        if (!incomingExpenseId.isNullOrBlank()) {
            if (!incomingNotifTripCode.isNullOrBlank() && incomingNotifTripCode != tripCode) {
                switchTrip(incomingNotifTripCode)
            }
            activeDetailExpenseId = incomingExpenseId
            currentTab = HissabTab.EXPENSES
            onConsumedExpenseId()
        }
    }

    // System Back on secondary tabs returns to Expenses instead of exiting app
    BackHandler(enabled = currentTab != HissabTab.EXPENSES) {
        currentTab = HissabTab.EXPENSES
    }

    // Connect Firebase real-time sync whenever tripCode changes or user retries
    DisposableEffect(tripCode, syncReconnectNonce) {
        var isFirstRemoteExpenseSnapshot = true
        syncManager.onWriteError = { msg ->
            syncHint = msg
            scope.launch { snackbarHostState.showSnackbar(msg) }
        }
        syncManager.initAndConnect(
            tripCode = tripCode,
            myName = myName,
            onStatus = { status, hint ->
                syncStatus = status
                syncHint = hint
            },
            onAuthenticated = { fbUid ->
                if (myUid != fbUid) {
                    val oldUid = myUid
                    myUid = fbUid
                    val idx = members.indexOfFirst { it.uid == oldUid }
                    if (idx >= 0) {
                        members[idx] = Member(fbUid, myName)
                    } else if (members.none { it.uid == fbUid }) {
                        members.add(0, Member(fbUid, myName))
                    }
                    // Preserve ownership of any expenses/loans created offline before first sign-in
                    for (i in expenses.indices) {
                        val e = expenses[i]
                        val updatedItems = e.items.map { item ->
                            if (oldUid in item.claimedByUids) {
                                item.copy(claimedByUids = item.claimedByUids.map { if (it == oldUid) fbUid else it }.distinct())
                            } else item
                        }
                        val remapped = e.copy(
                            paidByUid = if (e.paidByUid == oldUid) fbUid else e.paidByUid,
                            createdByUid = if (e.createdByUid == oldUid) fbUid else e.createdByUid,
                            items = updatedItems,
                            excludedMemberUids = e.excludedMemberUids.map { if (it == oldUid) fbUid else it }.distinct(),
                            frozenMemberUids = e.frozenMemberUids.map { if (it == oldUid) fbUid else it }.distinct(),
                            settledMemberUids = e.settledMemberUids.map { if (it == oldUid) fbUid else it }.distinct()
                        )
                        if (remapped != e) expenses[i] = remapped
                    }
                    for (i in microLoans.indices) {
                        val l = microLoans[i]
                        if (l.lenderUid == oldUid || l.borrowerUid == oldUid) {
                            microLoans[i] = l.copy(
                                lenderUid = if (l.lenderUid == oldUid) fbUid else l.lenderUid,
                                borrowerUid = if (l.borrowerUid == oldUid) fbUid else l.borrowerUid
                            )
                        }
                    }
                    // Friends added by hand before the first sign-in never reached the cloud
                    members.filter { it.uid.startsWith("local_") }
                        .forEach { syncManager.upsertMember(tripCode, it) }
                    persistLocal()
                }
            },
            onMembersChanged = { remoteMembers, fromServer ->
                remoteMembers.forEach { rm ->
                    val existingIdx = members.indexOfFirst { it.uid == rm.uid }
                    if (existingIdx >= 0) members[existingIdx] = rm else members.add(rm)
                }
                // Preserve locally added friends that haven't been acknowledged by the server yet
                if (fromServer) {
                    val remoteIds = remoteMembers.map { it.uid }.toSet()
                    pendingLocalFriendUids.removeAll { it in remoteIds }
                    members.removeAll { it.uid != myUid && it.uid !in remoteIds && it.uid !in pendingLocalFriendUids }
                }
                if (members.none { it.uid == myUid }) {
                    members.add(0, Member(myUid, myName))
                }
                persistLocal()
            },
            onExpensesChanged = { remoteExpenses, fromServer ->
                val memberMap = members.associate { it.uid to it.name }
                remoteExpenses.forEach { rem ->
                    val idx = expenses.indexOfFirst { it.id == rem.id }
                    if (idx >= 0) {
                        expenses[idx] = rem
                    } else {
                        expenses.add(0, rem)
                        // Notify ONLY for Food expenses uploaded by another member
                        if (!isFirstRemoteExpenseSnapshot &&
                            rem.category == ExpenseCategory.FOOD &&
                            rem.createdByUid != myUid &&
                            myUid !in rem.frozenMemberUids &&
                            myUid !in rem.excludedMemberUids &&
                            rem.id !in notifiedIds
                        ) {
                            notifiedIds.add(rem.id)
                            NotificationHelper.showFoodUploadedNotification(
                                context = context,
                                tripCode = tripCode,
                                expenseId = rem.id,
                                title = rem.title,
                                uploaderName = memberMap[rem.createdByUid] ?: "A friend"
                            )
                        }
                    }
                }
                if (fromServer) {
                    isFirstRemoteExpenseSnapshot = false
                }
                expenses.sortByDescending { it.timestamp }
                if (fromServer && needsBackfill("expenses")) {
                    val remoteIds = remoteExpenses.map { it.id }.toSet()
                    val key = "$tripCode/expenses"
                    expenses.filter { it.createdByUid == myUid && it.tripCode == tripCode && it.id !in remoteIds }
                        .forEach {
                            syncManager.upsertExpense(
                                tripCode = tripCode,
                                expense = it.copy(editCount = 0),
                                onFailure = { backfilledKeys.remove(key) }
                            )
                        }
                }
                persistLocal()
            },
            onPrivateLoansChanged = { remoteLoans, fromServer ->
                remoteLoans.forEach { rl ->
                    val idx = microLoans.indexOfFirst { it.id == rl.id }
                    if (idx >= 0) microLoans[idx] = rl else microLoans.add(0, rl)
                }
                microLoans.sortByDescending { it.timestamp }
                if (fromServer && needsBackfill("loans")) {
                    val remoteIds = remoteLoans.map { it.id }.toSet()
                    microLoans.filter { it.lenderUid == myUid && it.tripCode == tripCode && it.id !in remoteIds }
                        .forEach { syncManager.upsertMicroLoan(tripCode, it) }
                }
                persistLocal()
            }
        )
        onDispose {
            syncManager.detachListeners()
        }
    }

    val pendingSettleCount = expenses.count {
        SplitCalculator.isPendingGlowForUser(it, members, myUid)
    }
    val pendingLendCount = microLoans.count {
        !it.isSettled && (it.lenderUid == myUid || it.borrowerUid == myUid)
    }

    HissabTheme(isDarkTheme = isDarkTheme) {
        // Keep Android status bar & navigation bar icons readable in both Day and Night modes
        val view = LocalView.current
        val bgColor = MaterialTheme.colorScheme.background
        val navBarColor = MaterialTheme.colorScheme.surfaceContainer
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                window.statusBarColor = bgColor.toArgb()
                window.navigationBarColor = navBarColor.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface
                    )
                }
            },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            "Hissab",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    actions = {
                        IconButton(
                            onClick = {
                                isDarkTheme = !isDarkTheme
                                persistLocal()
                            }
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle Day/Night Theme",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (currentTab == HissabTab.EXPENSES) {
                    FloatingActionButton(
                        onClick = {
                            editingExpense = null
                            scanError = null
                            scannedFoodPayload = null
                            scannedFuelPayload = null
                            showAddEditDialog = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add Expense")
                    }
                }
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    HissabTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        val badgeCount = when (tab) {
                            HissabTab.SETTLE -> pendingSettleCount
                            HissabTab.LEND -> pendingLendCount
                            else -> 0
                        }
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = {
                                if (badgeCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.tertiary,
                                                contentColor = MaterialTheme.colorScheme.onTertiary
                                            ) {
                                                Text(badgeCount.toString())
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                when (currentTab) {
                    HissabTab.EXPENSES -> ExpensesScreen(
                        tripName = tripName,
                        syncStatus = syncStatus,
                        expenses = expenses,
                        members = members,
                        currentUserUid = myUid,
                        onOpenExpense = { activeDetailExpenseId = it.id },
                        onEditExpense = { exp ->
                            editingExpense = exp
                            scanError = null
                            scannedFoodPayload = null
                            scannedFuelPayload = null
                            showAddEditDialog = true
                        }
                    )

                    HissabTab.SETTLE -> SettleUpScreen(
                        tripName = tripName,
                        expenses = expenses,
                        members = members,
                        currentUserUid = myUid,
                        onOpenExpense = { activeDetailExpenseId = it.id },
                        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )

                    HissabTab.LEND -> LendScreen(
                        tripCode = tripCode,
                        currentUserUid = myUid,
                        currentUserName = myName,
                        members = members,
                        loans = microLoans,
                        onAddLoan = { loan ->
                            microLoans.add(0, loan)
                            persistLocal()
                            syncManager.upsertMicroLoan(tripCode, loan)
                            scope.launch { snackbarHostState.showSnackbar("Private loan saved.") }
                        },
                        onMarkLoanSettled = { loan ->
                            val idx = microLoans.indexOfFirst { it.id == loan.id }
                            if (idx >= 0) {
                                val current = microLoans[idx]
                                if (!current.isSettled && current.lenderUid == myUid) {
                                    val now = System.currentTimeMillis()
                                    val updated = current.copy(isSettled = true, settledAt = now)
                                    microLoans[idx] = updated
                                    persistLocal()
                                    syncManager.markLoanSettled(
                                        tripCode = tripCode,
                                        loanId = current.id,
                                        settledAt = now,
                                        onFailure = {
                                            val rIdx = microLoans.indexOfFirst { it.id == current.id }
                                            if (rIdx >= 0) {
                                                microLoans[rIdx] = current
                                                persistLocal()
                                            }
                                        }
                                    )
                                    scope.launch { snackbarHostState.showSnackbar("Loan marked as settled.") }
                                }
                            }
                        }
                    )

                    HissabTab.TRIP -> TripScreen(
                        myName = myName,
                        myUid = myUid,
                        tripName = tripName,
                        tripCode = tripCode,
                        members = members,
                        syncStatus = syncStatus,
                        syncHint = syncHint,
                        onSaveMyName = { newName ->
                            myName = newName
                            val idx = members.indexOfFirst { it.uid == myUid }
                            if (idx >= 0) members[idx] = Member(myUid, newName)
                            else members.add(0, Member(myUid, newName))
                            persistLocal()
                            syncManager.upsertMember(tripCode, Member(myUid, newName))
                            scope.launch { snackbarHostState.showSnackbar("Name saved: $newName") }
                        },
                        onJoinTripCode = { code ->
                            if (switchTrip(code)) {
                                scope.launch { snackbarHostState.showSnackbar("Switched to trip $tripCode") }
                            } else {
                                scope.launch { snackbarHostState.showSnackbar("Enter a different valid code (3–16 letters/digits).") }
                            }
                        },
                        onAddFriend = { friendName ->
                            val newFriend = Member(uid = "local_${UUID.randomUUID()}", name = friendName.trim().take(40))
                            members.add(newFriend)
                            pendingLocalFriendUids.add(newFriend.uid)
                            persistLocal()
                            syncManager.upsertMember(
                                tripCode = tripCode,
                                member = newFriend,
                                onSuccess = { pendingLocalFriendUids.remove(newFriend.uid) },
                                onFailure = { pendingLocalFriendUids.remove(newFriend.uid) }
                            )
                            scope.launch { snackbarHostState.showSnackbar("Added ${newFriend.name}") }
                        },
                        onRetrySync = {
                            syncReconnectNonce++
                        },
                        onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
                    )
                }
            }
        }

        // Add / Edit Expense Dialog
        if (showAddEditDialog) {
            AddEditExpenseDialog(
                existing = editingExpense,
                tripCode = tripCode,
                currentUserUid = myUid,
                isScanning = isScanningBill,
                scanError = scanError,
                scannedFoodPayload = scannedFoodPayload,
                scannedFuelPayload = scannedFuelPayload,
                onClearScanFeedback = { scanError = null },
                onConsumeScanPayloads = {
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                },
                onLaunchCameraScan = { cat ->
                    pendingScanCategory = cat
                    val hasCam = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasCam) {
                        startCameraCapture(cat)
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onDismiss = {
                    activeScanJob?.cancel()
                    activeScanJob = null
                    isScanningBill = false
                    showAddEditDialog = false
                    editingExpense = null
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                    scanError = null
                },
                onPrepareSave = { exp ->
                    // The form stays open underneath, so "Recheck" keeps everything typed
                    pendingSave = exp
                    showWarningDialog = true
                }
            )
        }

        // Mandatory warning popup before saving/editing
        if (showWarningDialog && pendingSave != null) {
            val isEdit = editingExpense != null
            val latest = editingExpense?.let { e -> expenses.firstOrNull { it.id == e.id } ?: e }
            val remaining = latest?.editsRemaining() ?: 2
            ExpenseWarningDialog(
                isEdit = isEdit,
                editsRemaining = remaining,
                onConfirm = {
                    // A second tap arrives after pendingSave is cleared and is ignored
                    val saved = pendingSave ?: return@ExpenseWarningDialog
                    if (isEdit) {
                        val idx = expenses.indexOfFirst { it.id == saved.id }
                        if (idx >= 0) {
                            val current = expenses[idx]
                            if (!current.canUserEdit(myUid)) {
                                scope.launch { snackbarHostState.showSnackbar("Edit blocked: limit reached or not creator.") }
                            } else if (current.title.trim() != saved.title.trim()) {
                                val updated = current.copy(
                                    title = saved.title.trim(),
                                    editCount = current.editCount + 1
                                )
                                expenses[idx] = updated
                                persistLocal()
                                syncManager.updateExpenseTitle(
                                    tripCode = tripCode,
                                    expenseId = updated.id,
                                    title = updated.title,
                                    editCount = updated.editCount,
                                    onFailure = {
                                        val rIdx = expenses.indexOfFirst { it.id == current.id }
                                        if (rIdx >= 0) {
                                            expenses[rIdx] = current
                                            persistLocal()
                                        }
                                    }
                                )
                            } else {
                                scope.launch { snackbarHostState.showSnackbar("No changes made — edit chance saved.") }
                            }
                        }
                    } else {
                        expenses.add(0, saved)
                        persistLocal()
                        syncManager.upsertExpense(tripCode, saved)
                    }
                    val finalExpense = saved

                    // Open the sheet for uploader without sending a redundant self-notification
                    if (!isEdit && finalExpense.category == ExpenseCategory.FOOD) {
                        notifiedIds.add(finalExpense.id)
                        persistLocal()
                        activeDetailExpenseId = finalExpense.id
                    }

                    showWarningDialog = false
                    showAddEditDialog = false
                    pendingSave = null
                    editingExpense = null
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                },
                onDismiss = { showWarningDialog = false }
            )
        }

        // Private Tap-to-View Detail Sheet
        val detailExpense = activeDetailExpenseId?.let { id -> expenses.firstOrNull { it.id == id } }
        if (detailExpense != null) {
            ExpenseDetailSheet(
                expense = detailExpense,
                members = members,
                currentUserUid = myUid,
                onDismiss = { activeDetailExpenseId = null },
                onEditClick = { exp ->
                    editingExpense = exp
                    scanError = null
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                    showAddEditDialog = true
                },
                onFreezeFoodSelection = { expenseId, selectedIds ->
                    val idx = expenses.indexOfFirst { it.id == expenseId }
                    if (idx >= 0) {
                        val current = expenses[idx]
                        if (myUid !in current.frozenMemberUids && myUid !in current.excludedMemberUids) {
                            val updatedItems = current.items.map { item ->
                                val newClaimants = if (item.id in selectedIds) {
                                    (item.claimedByUids + myUid).distinct()
                                } else {
                                    item.claimedByUids.filter { it != myUid }
                                }
                                item.copy(claimedByUids = newClaimants)
                            }
                            val updated = current.copy(
                                items = updatedItems,
                                frozenMemberUids = (current.frozenMemberUids + myUid).distinct()
                            )
                            expenses[idx] = updated
                            persistLocal()
                            syncManager.freezeFoodSelectionTransaction(
                                tripCode = tripCode,
                                expenseId = expenseId,
                                userUid = myUid,
                                selectedItemIds = selectedIds,
                                onSuccess = {
                                    scope.launch { snackbarHostState.showSnackbar("Selection frozen!") }
                                },
                                onFailure = {
                                    val i = expenses.indexOfFirst { it.id == expenseId }
                                    if (i >= 0) {
                                        val e = expenses[i]
                                        expenses[i] = e.copy(
                                            items = e.items.map { item ->
                                                item.copy(claimedByUids = item.claimedByUids - myUid)
                                            },
                                            frozenMemberUids = e.frozenMemberUids - myUid
                                        )
                                        persistLocal()
                                    }
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Couldn't save your pick. Check internet and tap OK again.")
                                    }
                                }
                            )
                        }
                    }
                },
                onToggleSettled = { expenseId, memberUid ->
                    val idx = expenses.indexOfFirst { it.id == expenseId }
                    if (idx >= 0) {
                        val current = expenses[idx]
                        if (current.createdByUid == myUid && memberUid !in current.settledMemberUids) {
                            val updated = current.copy(
                                settledMemberUids = (current.settledMemberUids + memberUid).distinct()
                            )
                            expenses[idx] = updated
                            persistLocal()
                            syncManager.markSettled(
                                tripCode = tripCode,
                                expenseId = expenseId,
                                memberUid = memberUid,
                                onFailure = {
                                    val rIdx = expenses.indexOfFirst { it.id == current.id }
                                    if (rIdx >= 0) {
                                        expenses[rIdx] = current
                                        persistLocal()
                                    }
                                }
                            )
                            scope.launch { snackbarHostState.showSnackbar("Marked settled — glow turned off!") }
                        }
                    }
                },
                onExcludeMember = { expenseId, memberUid ->
                    val idx = expenses.indexOfFirst { it.id == expenseId }
                    if (idx >= 0) {
                        val current = expenses[idx]
                        if (current.createdByUid == myUid) {
                            val prevShares = SplitCalculator.calculateShares(current, members)
                            val updatedItems = current.items.map { item ->
                                item.copy(claimedByUids = item.claimedByUids.filter { it != memberUid })
                            }
                            val intermediate = current.copy(
                                items = updatedItems,
                                excludedMemberUids = (current.excludedMemberUids + memberUid).distinct()
                            )
                            val nextShares = SplitCalculator.calculateShares(intermediate, members)
                            // Re-open settlement for any co-claimant whose owed share increased
                            val stillSettled = current.settledMemberUids.filter { uid ->
                                uid != memberUid && (nextShares[uid] ?: 0.0) <= (prevShares[uid] ?: 0.0) + 0.005
                            }
                            val updated = intermediate.copy(settledMemberUids = stillSettled)
                            expenses[idx] = updated
                            persistLocal()
                            syncManager.excludeMember(
                                tripCode = tripCode,
                                expenseId = expenseId,
                                memberUid = memberUid,
                                updatedItems = updatedItems,
                                onFailure = {
                                    val rIdx = expenses.indexOfFirst { it.id == current.id }
                                    if (rIdx >= 0) {
                                        expenses[rIdx] = current
                                        persistLocal()
                                    }
                                }
                            )
                            scope.launch { snackbarHostState.showSnackbar("Removed member from this bill only.") }
                        }
                    }
                }
            )
        }

        // Confirmation prompt for incoming deep-link trip switch
        pendingDeepLinkSwitch?.let { newCode ->
            AlertDialog(
                onDismissRequest = { pendingDeepLinkSwitch = null },
                title = { Text("Switch Trip?") },
                text = {
                    Text("An invite link wants to switch you from $tripCode to $newCode. Unsynced local changes on $tripCode will be cleared.")
                },
                confirmButton = {
                    Button(onClick = {
                        pendingDeepLinkSwitch = null
                        if (switchTrip(newCode)) {
                            scope.launch { snackbarHostState.showSnackbar("Joined trip $tripCode") }
                        }
                    }) { Text("Switch Trip") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeepLinkSwitch = null }) { Text("Stay") }
                }
            )
        }
    }
}
