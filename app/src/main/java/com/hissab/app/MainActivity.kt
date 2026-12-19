package com.hissab.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private var deepLinkTripCode by mutableStateOf<String?>(null)
    private var openExpenseIdFromNotif by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Ensure zero orphaned scan photos remain from any prior killed session
        BillReceiptParser.cleanupTempScans(this)
        NotificationHelper.ensureChannel(this)
        handleIncomingIntent(intent)

        setContent {
            HissabRoot(
                incomingTripCode = deepLinkTripCode,
                onConsumedTripCode = { deepLinkTripCode = null },
                incomingExpenseId = openExpenseIdFromNotif,
                onConsumedExpenseId = { openExpenseIdFromNotif = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val uriTrip = intent?.data?.lastPathSegment?.trim()?.uppercase()
        if (!uriTrip.isNullOrBlank()) {
            deepLinkTripCode = uriTrip
        }
        val expId = intent?.getStringExtra(NotificationHelper.EXTRA_EXPENSE_ID)
        if (!expId.isNullOrBlank()) {
            openExpenseIdFromNotif = expId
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
    var pendingScanCategory by remember { mutableStateOf(ExpenseCategory.FOOD) }
    var tempScanTarget by remember { mutableStateOf<TempScanTarget?>(null) }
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
                notifiedExpenseIds = notifiedIds.toSet()
            )
        )
    }

    // Request notification permission once on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // Camera capture launcher (saves transiently to cacheDir/temp_scans, parsed & deleted immediately!)
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val target = tempScanTarget
        tempScanTarget = null
        if (!success || target == null) {
            target?.file?.delete()
            return@rememberLauncherForActivityResult
        }
        isScanningBill = true
        scanError = null
        scope.launch {
            val result = BillReceiptParser.parseAndDiscard(target.file, pendingScanCategory)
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
            tempScanTarget = target
            takePictureLauncher.launch(target.uri)
        } catch (e: Exception) {
            tempScanTarget?.file?.delete()
            tempScanTarget = null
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

    // Handle invite deep link
    LaunchedEffect(incomingTripCode) {
        if (!incomingTripCode.isNullOrBlank() && incomingTripCode != tripCode) {
            tripCode = incomingTripCode
            persistLocal()
            syncReconnectNonce++
            snackbarHostState.showSnackbar("Joined trip $incomingTripCode")
        }
        if (incomingTripCode != null) onConsumedTripCode()
    }

    // Handle opening specific Food bill from notification tap
    LaunchedEffect(incomingExpenseId) {
        if (!incomingExpenseId.isNullOrBlank()) {
            activeDetailExpenseId = incomingExpenseId
            currentTab = HissabTab.EXPENSES
            onConsumedExpenseId()
        }
    }

    // Connect Firebase real-time sync whenever tripCode changes or user retries
    DisposableEffect(tripCode, syncReconnectNonce) {
        var isFirstRemoteExpenseSnapshot = true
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
                    persistLocal()
                }
            },
            onMembersChanged = { remoteMembers ->
                remoteMembers.forEach { rm ->
                    val existingIdx = members.indexOfFirst { it.uid == rm.uid }
                    if (existingIdx >= 0) members[existingIdx] = rm else members.add(rm)
                }
                if (members.none { it.uid == myUid }) {
                    members.add(0, Member(myUid, myName))
                }
                persistLocal()
            },
            onExpensesChanged = { remoteExpenses ->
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
                            rem.id !in notifiedIds
                        ) {
                            notifiedIds.add(rem.id)
                            NotificationHelper.showFoodUploadedNotification(
                                context = context,
                                expenseId = rem.id,
                                title = rem.title,
                                uploaderName = memberMap[rem.createdByUid] ?: "A friend"
                            )
                        }
                    }
                }
                isFirstRemoteExpenseSnapshot = false
                expenses.sortByDescending { it.timestamp }
                persistLocal()
            },
            onPrivateLoansChanged = { remoteLoans ->
                remoteLoans.forEach { rl ->
                    val idx = microLoans.indexOfFirst { it.id == rl.id }
                    if (idx >= 0) microLoans[idx] = rl else microLoans.add(0, rl)
                }
                microLoans.sortByDescending { it.timestamp }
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
                                val updated = loan.copy(
                                    isSettled = true,
                                    settledAt = System.currentTimeMillis()
                                )
                                microLoans[idx] = updated
                                persistLocal()
                                syncManager.upsertMicroLoan(tripCode, updated)
                                scope.launch { snackbarHostState.showSnackbar("Loan marked as settled.") }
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
                            tripCode = code
                            expenses.clear()
                            microLoans.clear()
                            persistLocal()
                            syncReconnectNonce++
                            scope.launch { snackbarHostState.showSnackbar("Switched to trip $code") }
                        },
                        onAddFriend = { friendName ->
                            val newFriend = Member(uid = "local_${UUID.randomUUID()}", name = friendName)
                            members.add(newFriend)
                            persistLocal()
                            syncManager.upsertMember(tripCode, newFriend)
                            scope.launch { snackbarHostState.showSnackbar("Added $friendName") }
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
                    showAddEditDialog = false
                    editingExpense = null
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                    scanError = null
                },
                onPrepareSave = { exp ->
                    pendingSave = exp
                    showAddEditDialog = false
                    showWarningDialog = true
                }
            )
        }

        // Mandatory warning popup before saving/editing
        if (showWarningDialog && pendingSave != null) {
            val isEdit = editingExpense != null
            val remaining = editingExpense?.editsRemaining() ?: 2
            ExpenseWarningDialog(
                isEdit = isEdit,
                editsRemaining = remaining,
                onConfirm = {
                    val saved = pendingSave!!
                    val finalExpense = if (isEdit) {
                        saved.copy(editCount = saved.editCount + 1)
                    } else {
                        saved
                    }
                    val idx = expenses.indexOfFirst { it.id == finalExpense.id }
                    if (idx >= 0) expenses[idx] = finalExpense else expenses.add(0, finalExpense)
                    persistLocal()
                    syncManager.upsertExpense(tripCode, finalExpense)

                    // Only Food triggers selection prompt/notification
                    if (!isEdit && finalExpense.category == ExpenseCategory.FOOD) {
                        notifiedIds.add(finalExpense.id)
                        persistLocal()
                        NotificationHelper.showFoodUploadedNotification(
                            context = context,
                            expenseId = finalExpense.id,
                            title = finalExpense.title,
                            uploaderName = myName
                        )
                        activeDetailExpenseId = finalExpense.id
                    }

                    showWarningDialog = false
                    pendingSave = null
                    editingExpense = null
                    scannedFoodPayload = null
                    scannedFuelPayload = null
                },
                onDismiss = {
                    showWarningDialog = false
                    showAddEditDialog = true
                }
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
                                selectedItemIds = selectedIds
                            )
                            scope.launch { snackbarHostState.showSnackbar("Selection frozen!") }
                        }
                    }
                },
                onToggleSettled = { expenseId, memberUid ->
                    val idx = expenses.indexOfFirst { it.id == expenseId }
                    if (idx >= 0) {
                        val current = expenses[idx]
                        if (current.createdByUid == myUid) {
                            val updated = current.copy(
                                settledMemberUids = (current.settledMemberUids + memberUid).distinct()
                            )
                            expenses[idx] = updated
                            persistLocal()
                            syncManager.upsertExpense(tripCode, updated)
                            scope.launch { snackbarHostState.showSnackbar("Marked settled — glow turned off!") }
                        }
                    }
                },
                onExcludeMember = { expenseId, memberUid ->
                    val idx = expenses.indexOfFirst { it.id == expenseId }
                    if (idx >= 0) {
                        val current = expenses[idx]
                        if (current.createdByUid == myUid) {
                            val updatedItems = current.items.map { item ->
                                item.copy(claimedByUids = item.claimedByUids.filter { it != memberUid })
                            }
                            val updated = current.copy(
                                items = updatedItems,
                                excludedMemberUids = (current.excludedMemberUids + memberUid).distinct(),
                                settledMemberUids = current.settledMemberUids.filter { it != memberUid }
                            )
                            expenses[idx] = updated
                            persistLocal()
                            syncManager.upsertExpense(tripCode, updated)
                            scope.launch { snackbarHostState.showSnackbar("Removed member from this bill only.") }
                        }
                    }
                }
            )
        }
    }
}
