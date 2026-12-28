package com.hissab.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hissab.app.data.Member
import com.hissab.app.data.MicroLoan
import com.hissab.app.data.SplitCalculator
import com.hissab.app.data.publicName
import com.hissab.app.ui.components.GlowingStatusCard
import com.hissab.app.ui.components.HighContrastBadge
import com.hissab.app.ui.components.readableTextFieldColors
import com.hissab.app.ui.theme.HissabTheme
import java.util.UUID

@Composable
fun LendScreen(
    tripCode: String,
    currentUserUid: String,
    currentUserName: String,
    members: List<Member>,
    loans: List<MicroLoan>,
    onAddLoan: (MicroLoan) -> Unit,
    onMarkLoanSettled: (MicroLoan) -> Unit
) {
    val extras = HissabTheme.extras
    // Extra client-side privacy guard: only loans involving currentUserUid
    // Not wrapped in remember(loans): the list object never changes identity, so it would go stale
    val myPrivateLoans = loans.filter { it.lenderUid == currentUserUid || it.borrowerUid == currentUserUid }
        .sortedByDescending { it.timestamp }
    val otherFriends = members.filter { it.uid != currentUserUid }
    val nameOf = members.associate { it.uid to it.name }

    var showAddLoanDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                "Strictly private: each micro-loan is visible only to the lender and borrower.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (myPrivateLoans.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.Handshake,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        "No private micro-loans yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Tap Lend Money below to record a 1-on-1 loan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(myPrivateLoans, key = { it.id }) { loan ->
                    val amLender = loan.lenderUid == currentUserUid
                    val isPending = !loan.isSettled

                    GlowingStatusCard(
                        isGlowing = isPending,
                        isSettledStyle = !isPending
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    if (amLender) "You lent to ${nameOf[loan.borrowerUid] ?: loan.borrowerName}"
                                    else "${nameOf[loan.lenderUid] ?: loan.lenderName} lent to you",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isPending) extras.glowCardTitle else extras.settledCardTitle
                                )
                                Text(
                                    loan.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isPending) extras.glowCardSubtitle else extras.settledCardSubtitle
                                )
                                Text(
                                    SplitCalculator.formatRupees(loan.amount),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (isPending) extras.glowCardTitle else extras.settledCardTitle,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (loan.isSettled) {
                                HighContrastBadge(
                                    text = "Settled",
                                    bgColor = extras.settledBadgeBg,
                                    textColor = extras.settledBadgeText,
                                    icon = Icons.Rounded.CheckCircle
                                )
                            } else if (amLender) {
                                Button(
                                    onClick = { onMarkLoanSettled(loan) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = extras.glowBadgeBg,
                                        contentColor = extras.glowBadgeText
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text("Mark Settled", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                HighContrastBadge(
                                    text = "Pending",
                                    bgColor = extras.glowBadgeBg,
                                    textColor = extras.glowBadgeText,
                                    icon = Icons.Rounded.Schedule
                                )
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = { showAddLoanDialog = true },
            enabled = otherFriends.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (otherFriends.isEmpty()) "Add a friend in Trip tab first" else "Lend Money (Private)")
        }
    }

    if (showAddLoanDialog && otherFriends.isNotEmpty()) {
        AddMicroLoanDialog(
            friends = otherFriends,
            tripCode = tripCode,
            lenderUid = currentUserUid,
            lenderName = currentUserName,
            onDismiss = { showAddLoanDialog = false },
            onSave = { loan ->
                showAddLoanDialog = false
                onAddLoan(loan)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddMicroLoanDialog(
    friends: List<Member>,
    tripCode: String,
    lenderUid: String,
    lenderName: String,
    onDismiss: () -> Unit,
    onSave: (MicroLoan) -> Unit
) {
    var selectedFriend by remember { mutableStateOf(friends.first()) }
    var expanded by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var submitted by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("New Private Micro-Loan") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = selectedFriend.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Friend") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        colors = readableTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        friends.forEach { friend ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        friend.name,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    selectedFriend = friend
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("What was it for?") },
                    singleLine = true,
                    colors = readableTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = readableTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (errorText != null) {
                    Text(
                        errorText!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !submitted,
                onClick = {
                    if (submitted) return@Button
                    val amt = SplitCalculator.parsePositiveAmount(amountText)
                    if (amt == null) {
                        errorText = "Enter a valid amount between ₹0.01 and ₹1,00,00,000."
                        return@Button
                    }
                    submitted = true
                    onSave(
                        MicroLoan(
                            id = UUID.randomUUID().toString(),
                            tripCode = tripCode,
                            lenderUid = lenderUid,
                            lenderName = publicName(lenderName, lenderUid),
                            borrowerUid = selectedFriend.uid,
                            borrowerName = selectedFriend.name,
                            reason = reason.trim().take(80).ifBlank { "Personal loan" },
                            amount = amt
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Save Loan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}
