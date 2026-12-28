package com.hissab.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.*
import com.hissab.app.ui.components.CategoryIconBadge
import com.hissab.app.ui.components.GlowingStatusCard
import com.hissab.app.ui.components.HighContrastBadge
import com.hissab.app.ui.theme.HissabTheme

@Composable
fun ExpensesScreen(
    tripName: String,
    syncStatus: SyncStatus,
    expenses: List<Expense>,
    members: List<Member>,
    currentUserUid: String,
    onOpenExpense: (Expense) -> Unit,
    onEditExpense: (Expense) -> Unit
) {
    val extras = HissabTheme.extras
    val memberMap = members.associate { it.uid to it.name }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            tripName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "${expenses.size} bill(s) • Tap any card for details",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HighContrastBadge(
                        text = if (syncStatus == SyncStatus.ONLINE) "Synced" else "Local",
                        bgColor = if (syncStatus == SyncStatus.ONLINE) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            extras.lockChipBg
                        },
                        textColor = if (syncStatus == SyncStatus.ONLINE) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            extras.lockChipText
                        },
                        icon = if (syncStatus == SyncStatus.ONLINE) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff
                    )
                }
            }
        }

        if (expenses.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        "No trip bills yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Tap + to add Food, Fuel, or Stay expenses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(expenses, key = { it.id }) { exp ->
                val isUploader = exp.createdByUid == currentUserUid
                val uploaderName = if (isUploader) "You" else (memberMap[exp.createdByUid] ?: "Friend")
                val needsPick = SplitCalculator.needsFoodPickFromUser(exp, currentUserUid)
                val isGlowing = SplitCalculator.isPendingGlowForUser(exp, members, currentUserUid)
                val isExcluded = currentUserUid in exp.excludedMemberUids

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
                                "${exp.category.label} • Added by $uploaderName",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isGlowing) extras.glowCardSubtitle else extras.settledCardSubtitle
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val badgeLabel = when {
                                    needsPick -> "Pick Items"
                                    isExcluded -> "Excluded"
                                    isGlowing -> "Pending"
                                    else -> "Settled"
                                }
                                HighContrastBadge(
                                    text = badgeLabel,
                                    bgColor = if (isGlowing) extras.glowBadgeBg else extras.settledBadgeBg,
                                    textColor = if (isGlowing) extras.glowBadgeText else extras.settledBadgeText,
                                    icon = when {
                                        needsPick -> Icons.Rounded.NotificationsActive
                                        isGlowing -> Icons.Rounded.Schedule
                                        else -> Icons.Rounded.CheckCircle
                                    }
                                )
                                if (exp.aiScanned) {
                                    HighContrastBadge(
                                        text = "Scanned",
                                        bgColor = extras.lockChipBg,
                                        textColor = extras.lockChipText,
                                        icon = Icons.Rounded.Lock
                                    )
                                }
                            }
                        }

                        if (exp.canUserEdit(currentUserUid)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { onEditExpense(exp) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = "Edit expense",
                                        tint = if (isGlowing) extras.glowCardTitle else extras.settledCardTitle,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    "${exp.editsRemaining()}/2",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isGlowing) extras.glowCardSubtitle else extras.settledCardSubtitle
                                )
                            }
                        } else {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = if (isGlowing) extras.glowCardSubtitle else extras.settledCardSubtitle
                            )
                        }
                    }
                }
            }
        }
    }
}
