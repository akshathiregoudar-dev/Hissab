package com.hissab.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.*
import com.hissab.app.ui.components.CategoryIconBadge
import com.hissab.app.ui.components.GlowingStatusCard
import com.hissab.app.ui.components.HighContrastBadge
import com.hissab.app.ui.theme.HissabTheme

private enum class SettleFilter(val label: String) {
    ALL("All"),
    PENDING("Pending"),
    SETTLED("Settled")
}

@Composable
fun SettleUpScreen(
    tripName: String,
    expenses: List<Expense>,
    members: List<Member>,
    currentUserUid: String,
    onOpenExpense: (Expense) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val extras = HissabTheme.extras
    val clipboard = LocalClipboardManager.current
    val memberMap = members.associate { it.uid to it.name }
    var filter by remember { mutableStateOf(SettleFilter.ALL) }

    val filteredExpenses = expenses.filter { exp ->
        val pending = SplitCalculator.isPendingGlowForUser(exp, members, currentUserUid)
        when (filter) {
            SettleFilter.ALL -> true
            SettleFilter.PENDING -> pending
            SettleFilter.SETTLED -> !pending && currentUserUid !in exp.excludedMemberUids
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Tap an entry to view your private balance. Glowing orange means pending.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettleFilter.entries.forEach { f ->
                val selected = filter == f
                FilterChip(
                    selected = selected,
                    onClick = { filter = f },
                    label = {
                        Text(
                            f.label,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        }

        if (filteredExpenses.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (filter == SettleFilter.PENDING) "Nothing pending — all clear!" else "No expenses in this view.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(filteredExpenses, key = { it.id }) { exp ->
                    val isUploader = exp.createdByUid == currentUserUid
                    val uploaderName = if (isUploader) "You" else (memberMap[exp.createdByUid] ?: "Friend")
                    val isGlowing = SplitCalculator.isPendingGlowForUser(exp, members, currentUserUid)
                    val isExcluded = currentUserUid in exp.excludedMemberUids
                    val needsPick = SplitCalculator.needsFoodPickFromUser(exp, currentUserUid)

                    GlowingStatusCard(
                        isGlowing = isGlowing,
                        isSettledStyle = !isGlowing,
                        onClick = { onOpenExpense(exp) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CategoryIconBadge(
                                category = exp.category,
                                isGlowing = isGlowing,
                                isSettledStyle = !isGlowing
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    exp.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (isGlowing) extras.glowCardTitle else extras.settledCardTitle
                                )
                                Text(
                                    "${exp.category.label} • Uploaded by $uploaderName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isGlowing) extras.glowCardSubtitle else extras.settledCardSubtitle
                                )
                                Text(
                                    when {
                                        isUploader && isGlowing -> "Tap to check participants & mark settled"
                                        isUploader -> "All participants settled"
                                        needsPick -> "Tap to select what you ate"
                                        isExcluded -> "Not included in this bill"
                                        isGlowing -> "Tap to view your private balance"
                                        else -> "Settled — tap for details"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isGlowing) extras.glowCardSubtitle else extras.settledCardSubtitle
                                )
                            }

                            HighContrastBadge(
                                text = when {
                                    isExcluded -> "Excluded"
                                    isGlowing -> "Pending"
                                    else -> "Settled"
                                },
                                bgColor = if (isGlowing) extras.glowBadgeBg else extras.settledBadgeBg,
                                textColor = if (isGlowing) extras.glowBadgeText else extras.settledBadgeText,
                                icon = if (isGlowing) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = {
                val summary = SplitCalculator.formatPrivateWhatsAppSummary(
                    tripName = tripName,
                    currentUserUid = currentUserUid,
                    members = members,
                    expenses = expenses
                )
                clipboard.setText(AnnotatedString(summary))
                onShowMessage("Private WhatsApp summary copied!")
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Copy WhatsApp Summary")
        }
    }
}
