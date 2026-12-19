package com.hissab.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hissab.app.data.*
import com.hissab.app.ui.screens.ExpenseWarningDialog
import com.hissab.app.ui.screens.SettleUpContent
import com.hissab.app.ui.theme.HissabTheme
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val joinedTripCode = intent?.data?.lastPathSegment ?: "TRIP26"
        setContent {
            HissabApp(initialTripCode = joinedTripCode)
        }
    }
}

private enum class HissabTab(val label: String, val icon: ImageVector) {
    EXPENSES("Expenses", Icons.Rounded.ReceiptLong),
    SETTLE("Settle Up", Icons.Rounded.AccountBalanceWallet),
    TRIP("Trip", Icons.Rounded.Group)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HissabApp(initialTripCode: String) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var isDarkTheme by remember { mutableStateOf(false) }
    var currentTab by remember { mutableStateOf(HissabTab.EXPENSES) }

    val currentUserUid = "u1"
    val tripName = "Friends Trip"
    val tripCode by remember { mutableStateOf(initialTripCode) }

    val members = remember {
        mutableStateListOf(
            Member("u1", "You"),
            Member("u2", "Friend 1"),
            Member("u3", "Friend 2")
        )
    }

    val expenses = remember { mutableStateListOf<Expense>() }
    val settledKeys = remember { mutableStateListOf<String>() }

    var showEntryDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var pendingSave by remember { mutableStateOf<Expense?>(null) }
    var showWarningDialog by remember { mutableStateOf(false) }

    val memberMap = members.associate { it.uid to it.name }
    val netBalances = SplitCalculator.computeNetBalances(members, expenses)
    val transfers = SplitCalculator.simplifyDebts(memberMap, netBalances).map { t ->
        val key = "${t.fromUid}_${t.toUid}"
        t.copy(isSettled = settledKeys.contains(key))
    }

    HissabTheme(isDarkTheme = isDarkTheme) {
        Scaffold(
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
                            editingExpense = null
                            showEntryDialog = true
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
                            onClick = { currentTab = tab },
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
                                OutlinedButton(
                                    onClick = {
                                        val queued = Expense(
                                            id = UUID.randomUUID().toString(),
                                            tripCode = tripCode,
                                            title = "Bill Photo (Waiting for Wi-Fi)",
                                            category = ExpenseCategory.FOOD,
                                            paidByUid = currentUserUid,
                                            createdByUid = currentUserUid,
                                            totalAmount = 0.0,
                                            status = BillSyncStatus.PENDING_WIFI_PARSE
                                        )
                                        expenses.add(0, queued)
                                        BillParseWorker.enqueueWhenOnWifi(context)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.CloudQueue, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Queue Bill Photo for Wi-Fi Scan")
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
                                        paidByName = memberMap[exp.paidByUid] ?: "Friend",
                                        canEdit = exp.canUserEdit(currentUserUid),
                                        onEditClick = {
                                            editingExpense = exp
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
                            transfers = transfers,
                            onMarkSettled = { t ->
                                val key = "${t.fromUid}_${t.toUid}"
                                if (!settledKeys.contains(key)) settledKeys.add(key)
                            }
                        )
                    }

                    HissabTab.TRIP -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Trip Invite Link", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "hissab://join/$tripCode",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Button(
                                        onClick = {
                                            clipboard.setText(AnnotatedString("hissab://join/$tripCode"))
                                        }
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Copy Invite Link")
                                    }
                                }
                            }

                            Text("Members (${members.size})", style = MaterialTheme.typography.titleMedium)
                            members.forEach { member ->
                                Text("• ${member.name}")
                            }
                        }
                    }
                }
            }
        }

        if (showEntryDialog) {
            ExpenseEntryDialog(
                existing = editingExpense,
                tripCode = tripCode,
                currentUserUid = currentUserUid,
                onDismiss = { showEntryDialog = false },
                onPrepareSave = { exp ->
                    pendingSave = exp
                    showEntryDialog = false
                    showWarningDialog = true
                }
            )
        }

        if (showWarningDialog && pendingSave != null) {
            val isEdit = editingExpense != null
            val remaining = editingExpense?.editsRemaining() ?: 2
            ExpenseWarningDialog(
                isEdit = isEdit,
                editsRemaining = remaining,
                onConfirm = {
                    val saved = pendingSave!!
                    if (isEdit) {
                        val idx = expenses.indexOfFirst { it.id == saved.id }
                        if (idx >= 0) expenses[idx] = saved.copy(editCount = saved.editCount + 1)
                    } else {
                        expenses.add(0, saved)
                    }
                    showWarningDialog = false
                    pendingSave = null
                    editingExpense = null
                },
                onDismiss = {
                    showWarningDialog = false
                    showEntryDialog = true
                }
            )
        }
    }
}

@Composable
private fun ExpenseRow(
    expense: Expense,
    paidByName: String,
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
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(expense.title, fontWeight = FontWeight.SemiBold)
                Text(
                    "Paid by $paidByName • ${expense.status.label}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Edits left: ${expense.editsRemaining()}/2",
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (expense.totalAmount > 0.0) "₹${"%.0f".format(expense.totalAmount)}" else "Pending",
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
    existing: Expense?,
    tripCode: String,
    currentUserUid: String,
    onDismiss: () -> Unit,
    onPrepareSave: (Expense) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var amountText by remember { mutableStateOf(existing?.totalAmount?.takeIf { it > 0 }?.toString() ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: ExpenseCategory.FOOD) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) "Edit Expense" else "Add Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("What was it for?") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ExpenseCategory.FOOD, ExpenseCategory.FUEL, ExpenseCategory.STAY).forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = amountText.toDoubleOrNull() ?: 0.0
                    val exp = existing?.copy(
                        title = title.ifBlank { "Expense" },
                        totalAmount = amount,
                        category = category
                    ) ?: Expense(
                        id = UUID.randomUUID().toString(),
                        tripCode = tripCode,
                        title = title.ifBlank { "Expense" },
                        category = category,
                        paidByUid = currentUserUid,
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
