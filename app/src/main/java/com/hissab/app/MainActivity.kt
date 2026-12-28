package com.hissab.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hissab.app.data.*
import com.hissab.app.ui.screens.ExpenseWarningDialog
import com.hissab.app.ui.screens.SettleUpContent
import com.hissab.app.ui.theme.HissabTheme
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var incomingTripCode by mutableStateOf("TRIP26")
    private var pendingDeepLinkPrompt by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractVerifiedTripCode(intent)?.let { code ->
            incomingTripCode = code
        }
        setContent {
            HissabApp(
                initialTripCode = incomingTripCode,
                pendingDeepLinkCode = pendingDeepLinkPrompt,
                onAcceptDeepLink = { code ->
                    incomingTripCode = code
                    pendingDeepLinkPrompt = null
                },
                onDismissDeepLink = { pendingDeepLinkPrompt = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newCode = extractVerifiedTripCode(intent)
        if (newCode != null && newCode != incomingTripCode) {
            pendingDeepLinkPrompt = newCode
        }
    }

    private fun extractVerifiedTripCode(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        if (data.scheme != "hissab" || data.host != "join") return null
        val segments = data.pathSegments
        if (segments.size != 1) return null
        return SplitCalculator.sanitizeTripCode(segments.first())
    }
}

private enum class HissabTab(val label: String, val icon: ImageVector) {
    EXPENSES("Expenses", Icons.Rounded.ReceiptLong),
    SETTLE("Settle Up", Icons.Rounded.AccountBalanceWallet),
    TRIP("Trip", Icons.Rounded.Group)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HissabApp(
    initialTripCode: String,
    pendingDeepLinkCode: String? = null,
    onAcceptDeepLink: (String) -> Unit = {},
    onDismissDeepLink: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val db = remember { HissabDatabase.getInstance(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val systemDark = isSystemInDarkTheme()
    var isDarkTheme by rememberSaveable { mutableStateOf(systemDark) }
    var selectedTabName by rememberSaveable { mutableStateOf(HissabTab.EXPENSES.name) }
    val currentTab = runCatching { HissabTab.valueOf(selectedTabName) }.getOrDefault(HissabTab.EXPENSES)

    val currentUserUid = "u1"
    var tripName by rememberSaveable { mutableStateOf("Friends Trip") }
    var tripCode by remember(initialTripCode) { mutableStateOf(initialTripCode) }

    val members = remember {
        mutableStateListOf(
            Member("u1", "You"),
            Member("u2", "Friend 1"),
            Member("u3", "Friend 2")
        )
    }

    val expenses = remember { mutableStateListOf<Expense>() }
    val settledKeys = remember { mutableStateMapOf<String, SettlementRecord>() }

    // Load persisted expenses and settlements from Room whenever tripCode changes.
    LaunchedEffect(tripCode) {
        val savedExpenses = db.expenseDao().getExpensesForTrip(tripCode)
        expenses.clear()
        expenses.addAll(savedExpenses)

        val savedSettlements = db.settlementDao().getSettlementsForTrip(tripCode)
        settledKeys.clear()
        savedSettlements.forEach { settledKeys[it.key] = it }
    }

    var showEntryDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var pendingSave by remember { mutableStateOf<Expense?>(null) }
    var showWarningDialog by remember { mutableStateOf(false) }
    var isQueueing by remember { mutableStateOf(false) }

    var showAddMemberDialog by remember { mutableStateOf(false) }
    var renamingMember by remember { mutableStateOf<Member?>(null) }

    val uniqueMembers = members.distinctBy { it.uid }
    val memberMap = uniqueMembers.associate { it.uid to it.name }
    val netBalancesPaise = SplitCalculator.computeNetBalancesPaise(uniqueMembers, expenses)
    val transfers = SplitCalculator.simplifyDebtsPaise(memberMap, netBalancesPaise).map { t ->
        val key = SplitCalculator.settlementKey(t.fromUid, t.toUid, t.amountPaise)
        t.copy(isSettled = settledKeys.containsKey(key))
    }

    fun clearDialogState() {
        showEntryDialog = false
        showWarningDialog = false
        editingExpense = null
        pendingSave = null
    }

    HissabTheme(isDarkTheme = isDarkTheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Hissab", fontWeight = FontWeight.Bold) },
                    actions = {
                        IconButton(onClick = { isDarkTheme = !isDarkTheme }) {
                            Icon(
                                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle Day/Night Theme"
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                if (currentTab == HissabTab.EXPENSES) {
                    FloatingActionButton(
                        onClick = {
                            if (uniqueMembers.isEmpty()) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Add at least one member on the Trip tab first.")
                                }
                            } else {
                                clearDialogState()
                                showEntryDialog = true
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add Expense")
                    }
                }
            },
            bottomBar = {
                NavigationBar {
                    HissabTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { selectedTabName = tab.name },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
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
                    HissabTab.EXPENSES -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        enabled = !isQueueing,
                                        onClick = {
                                            isQueueing = true
                                            val alreadyPending = expenses.any {
                                                it.status == BillSyncStatus.PENDING_WIFI_PARSE && it.localPhotoPath == null
                                            }
                                            if (alreadyPending) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("A photo slot is already queued. Retry scan when online.")
                                                }
                                            } else {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Bill photo capture requires camera setup; retrying existing queue.")
                                                }
                                                BillParseWorker.enqueueImmediateRetry(context)
                                            }
                                            isQueueing = false
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.CloudQueue, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Bill Photo Queue")
                                    }
                                    if (expenses.any {
                                            it.status == BillSyncStatus.PENDING_WIFI_PARSE ||
                                                it.status == BillSyncStatus.FAILED
                                        }
                                    ) {
                                        TextButton(
                                            onClick = {
                                                BillParseWorker.enqueueImmediateRetry(context)
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Retrying bill scan on current network...")
                                                }
                                            }
                                        ) {
                                            Text("Retry")
                                        }
                                    }
                                }
                            }

                            if (expenses.isEmpty()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("Tap + to log your first trip expense")
                                    }
                                }
                            } else {
                                items(expenses, key = { it.id }) { exp ->
                                    ExpenseRow(
                                        expense = exp,
                                        paidByName = memberMap[exp.paidByUid] ?: "Unknown (${exp.paidByUid})",
                                        createdByName = memberMap[exp.createdByUid] ?: "Unknown (${exp.createdByUid})",
                                        canEdit = exp.canUserEdit(currentUserUid),
                                        onEditClick = {
                                            editingExpense = exp
                                            pendingSave = null
                                            showEntryDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HissabTab.SETTLE -> {
                        SettleUpContent(
                            tripName = tripName,
                            hasExpenses = expenses.any {
                                it.totalAmount > 0.0 &&
                                    it.status != BillSyncStatus.PENDING_WIFI_PARSE &&
                                    it.status != BillSyncStatus.SYNCING &&
                                    it.status != BillSyncStatus.FAILED
                            },
                            transfers = transfers,
                            onMarkSettled = { t ->
                                val key = SplitCalculator.settlementKey(t.fromUid, t.toUid, t.amountPaise)
                                val record = SettlementRecord(
                                    key = key,
                                    tripCode = tripCode,
                                    fromUid = t.fromUid,
                                    toUid = t.toUid,
                                    amountPaise = t.amountPaise,
                                    confirmedByUid = currentUserUid
                                )
                                settledKeys[key] = record
                                scope.launch {
                                    db.settlementDao().upsert(record)
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Marked ${t.fromName} → ${t.toName} settled",
                                        actionLabel = "Undo",
                                        duration = SnackbarDuration.Short
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        settledKeys.remove(key)
                                        db.settlementDao().deleteByKey(key)
                                    }
                                }
                            }
                        )
                    }

                    HissabTab.TRIP -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = tripName,
                                            onValueChange = { if (it.length <= 40) tripName = it },
                                            label = { Text("Trip Name") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        val inviteLink = "hissab://join/$tripCode"
                                        Text("Trip Invite Link", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            inviteLink,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(inviteLink))
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar("Invite link copied!")
                                                    }
                                                }
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, null)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Copy Link")
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "Join my trip \"$tripName\" on Hissab: $inviteLink")
                                                    }
                                                    context.startActivity(Intent.createChooser(shareIntent, "Share Invite Link"))
                                                }
                                            ) {
                                                Icon(Icons.Rounded.Share, contentDescription = "Share Invite Link")
                                                Spacer(Modifier.width(4.dp))
                                                Text("Share")
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Members (${uniqueMembers.size})",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    TextButton(onClick = { showAddMemberDialog = true }) {
                                        Icon(Icons.Rounded.PersonAdd, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Add")
                                    }
                                }
                            }

                            if (uniqueMembers.isEmpty()) {
                                item {
                                    Text(
                                        "No members yet. Add at least one member to log expenses.",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else {
                                items(uniqueMembers, key = { it.uid }) { member ->
                                    Card(
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(member.name, fontWeight = FontWeight.Medium)
                                            Row {
                                                IconButton(onClick = { renamingMember = member }) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename ${member.name}")
                                                }
                                                if (member.uid != currentUserUid && uniqueMembers.size > 1) {
                                                    IconButton(
                                                        onClick = {
                                                            val hasExpense = expenses.any { it.paidByUid == member.uid }
                                                            if (hasExpense) {
                                                                scope.launch {
                                                                    snackbarHostState.showSnackbar("Cannot remove ${member.name} while they have paid expenses.")
                                                                }
                                                            } else {
                                                                members.removeAll { it.uid == member.uid }
                                                            }
                                                        }
                                                    ) {
                                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove ${member.name}")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showEntryDialog) {
            // Preserve draft on "Recheck" by passing pendingSave ?: editingExpense.
            ExpenseEntryDialog(
                isEdit = editingExpense != null,
                existing = pendingSave ?: editingExpense,
                members = uniqueMembers,
                tripCode = tripCode,
                currentUserUid = currentUserUid,
                onDismiss = { clearDialogState() },
                onPrepareSave = { exp ->
                    pendingSave = exp
                    showEntryDialog = false
                    showWarningDialog = true
                }
            )
        }

        if (showWarningDialog && pendingSave != null) {
            val isEdit = editingExpense != null
            val liveExpense = editingExpense?.let { orig -> expenses.find { it.id == orig.id } }
            val remaining = liveExpense?.editsRemaining() ?: Expense.MAX_EDITS
            ExpenseWarningDialog(
                isEdit = isEdit,
                editsRemaining = remaining,
                onConfirm = {
                    val saved = pendingSave ?: return@ExpenseWarningDialog
                    if (isEdit) {
                        val idx = expenses.indexOfFirst { it.id == saved.id }
                        if (idx >= 0) {
                            val current = expenses[idx]
                            if (!current.canUserEdit(currentUserUid)) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Edit blocked: edit limit reached or not creator.")
                                }
                            } else {
                                val nextStatus = if (current.status == BillSyncStatus.PENDING_WIFI_PARSE ||
                                    current.status == BillSyncStatus.FAILED
                                ) BillSyncStatus.MANUAL else current.status
                                val updated = saved.copy(
                                    editCount = current.editCount + 1,
                                    status = nextStatus,
                                    createdByUid = current.createdByUid
                                )
                                expenses[idx] = updated
                                scope.launch {
                                    db.expenseDao().upsert(updated)
                                    snackbarHostState.showSnackbar("Expense updated (${updated.editsRemaining()} edit(s) left).")
                                }
                            }
                        }
                    } else {
                        val idx = expenses.indexOfFirst { it.id == saved.id }
                        if (idx >= 0) {
                            expenses[idx] = saved
                        } else {
                            expenses.add(0, saved)
                        }
                        scope.launch {
                            db.expenseDao().upsert(saved)
                            snackbarHostState.showSnackbar("Expense saved.")
                        }
                    }
                    clearDialogState()
                },
                onDismiss = {
                    showWarningDialog = false
                    showEntryDialog = true
                }
            )
        }

        if (showAddMemberDialog) {
            var newName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddMemberDialog = false },
                title = { Text("Add Member") },
                text = {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { if (it.length <= 30) newName = it },
                        label = { Text("Friend's Name") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    Button(
                        enabled = newName.isNotBlank(),
                        onClick = {
                            members.add(Member(uid = "u_${UUID.randomUUID().toString().take(8)}", name = newName.trim()))
                            showAddMemberDialog = false
                        }
                    ) {
                        Text("Add")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddMemberDialog = false }) { Text("Cancel") }
                }
            )
        }

        renamingMember?.let { target ->
            var nameText by remember(target.uid) { mutableStateOf(target.name) }
            AlertDialog(
                onDismissRequest = { renamingMember = null },
                title = { Text("Rename Member") },
                text = {
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { if (it.length <= 30) nameText = it },
                        label = { Text("Name") },
                        singleLine = true
                    )
                },
                confirmButton = {
                    Button(
                        enabled = nameText.isNotBlank(),
                        onClick = {
                            val idx = members.indexOfFirst { it.uid == target.uid }
                            if (idx >= 0) members[idx] = target.copy(name = nameText.trim())
                            renamingMember = null
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { renamingMember = null }) { Text("Cancel") }
                }
            )
        }

        pendingDeepLinkCode?.let { newCode ->
            AlertDialog(
                onDismissRequest = onDismissDeepLink,
                title = { Text("Switch Trip?") },
                text = { Text("An invite link asked to open trip $newCode. Switch to it now?") },
                confirmButton = {
                    Button(onClick = { onAcceptDeepLink(newCode) }) { Text("Switch") }
                },
                dismissButton = {
                    TextButton(onClick = onDismissDeepLink) { Text("Stay") }
                }
            )
        }
    }
}

@Composable
private fun ExpenseRow(
    expense: Expense,
    paidByName: String,
    createdByName: String,
    canEdit: Boolean,
    onEditClick: () -> Unit
) {
    val icon = when (expense.category) {
        ExpenseCategory.FOOD -> Icons.Rounded.Restaurant
        ExpenseCategory.FUEL -> Icons.Rounded.LocalGasStation
        ExpenseCategory.STAY -> Icons.Rounded.Hotel
        ExpenseCategory.ACTIVITY -> Icons.Rounded.Hiking
        ExpenseCategory.OTHER -> Icons.Rounded.Receipt
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                icon,
                contentDescription = expense.category.label,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(expense.title, fontWeight = FontWeight.SemiBold)
                Text(
                    "${expense.category.label} • Paid by $paidByName • ${expense.status.label}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Added by $createdByName • Edits left: ${expense.editsRemaining()}/${Expense.MAX_EDITS}",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (expense.totalAmount > 0.0 && expense.totalAmount.isFinite()) {
                        SplitCalculator.formatRupees(expense.totalAmount)
                    } else {
                        "Pending"
                    },
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (canEdit) {
                    TextButton(onClick = onEditClick) {
                        Text("Edit")
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpenseEntryDialog(
    isEdit: Boolean,
    existing: Expense?,
    members: List<Member>,
    tripCode: String,
    currentUserUid: String,
    onDismiss: () -> Unit,
    onPrepareSave: (Expense) -> Unit
) {
    val focusManager = LocalFocusManager.current
    var title by rememberSaveable(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var amountText by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.totalAmount?.takeIf { it > 0.0 && it.isFinite() }?.toString() ?: "")
    }
    var categoryName by rememberSaveable(existing?.id) {
        mutableStateOf((existing?.category ?: ExpenseCategory.FOOD).name)
    }
    var paidByUid by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.paidByUid ?: currentUserUid)
    }

    val category = runCatching { ExpenseCategory.valueOf(categoryName) }.getOrDefault(ExpenseCategory.FOOD)
    val parsedAmount = SplitCalculator.parseValidAmount(amountText)
    val amountError = amountText.isNotEmpty() && parsedAmount == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Edit Expense" else "Add Expense") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 60) title = it },
                    label = { Text("What was it for?") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹)") },
                    isError = amountError,
                    supportingText = if (amountError) {
                        { Text("Enter a valid amount between ₹0.01 and ₹1,00,00,000") }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Category", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExpenseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { categoryName = cat.name },
                            label = { Text(cat.label) }
                        )
                    }
                }
                Text("Paid by", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    members.forEach { member ->
                        FilterChip(
                            selected = paidByUid == member.uid,
                            onClick = { paidByUid = member.uid },
                            label = { Text(member.name) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = parsedAmount != null && members.any { it.uid == paidByUid },
                onClick = {
                    val amount = parsedAmount ?: return@Button
                    val exp = existing?.copy(
                        title = title.trim().ifBlank { "Expense" },
                        totalAmount = amount,
                        category = category,
                        paidByUid = paidByUid
                    ) ?: Expense(
                        id = UUID.randomUUID().toString(),
                        tripCode = tripCode,
                        title = title.trim().ifBlank { "Expense" },
                        category = category,
                        paidByUid = paidByUid,
                        createdByUid = currentUserUid,
                        totalAmount = amount,
                        status = BillSyncStatus.MANUAL
                    )
                    onPrepareSave(exp)
                }
            ) {
                Text("Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
