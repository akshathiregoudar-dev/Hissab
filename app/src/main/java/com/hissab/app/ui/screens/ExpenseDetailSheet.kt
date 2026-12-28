package com.hissab.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.*
import com.hissab.app.ui.components.CategoryIconBadge
import com.hissab.app.ui.components.HighContrastBadge
import com.hissab.app.ui.theme.HissabTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseDetailSheet(
    expense: Expense,
    members: List<Member>,
    currentUserUid: String,
    onDismiss: () -> Unit,
    onEditClick: (Expense) -> Unit,
    onFreezeFoodSelection: (expenseId: String, selectedItemIds: Set<String>) -> Unit,
    onToggleSettled: (expenseId: String, memberUid: String) -> Unit,
    onExcludeMember: (expenseId: String, memberUid: String) -> Unit
) {
    val extras = HissabTheme.extras
    val memberMap = members.associate { it.uid to it.name }
    val uploaderName = memberMap[expense.createdByUid] ?: "Friend"
    val isUploader = currentUserUid == expense.createdByUid
    val isExcluded = currentUserUid in expense.excludedMemberUids
    val isFrozen = currentUserUid in expense.frozenMemberUids
    val isSettledForMe = currentUserUid in expense.settledMemberUids

    val foodBreakdown = if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
        SplitCalculator.calculateFoodBreakdown(expense, members)
    } else null
    val shares = foodBreakdown?.memberShares ?: SplitCalculator.calculateEqualShares(expense, members)

    val draftSelectedIds = remember(expense.id, isFrozen) {
        mutableStateListOf<String>().apply {
            expense.items.forEach { item ->
                if (currentUserUid in item.claimedByUids) add(item.id)
            }
        }
    }

    var showFreezeConfirm by remember { mutableStateOf(false) }
    var memberPendingRemove by remember { mutableStateOf<Member?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CategoryIconBadge(
                    category = expense.category,
                    isGlowing = SplitCalculator.isPendingGlowForUser(expense, members, currentUserUid),
                    isSettledStyle = !SplitCalculator.isPendingGlowForUser(expense, members, currentUserUid)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        expense.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "${expense.category.label} • Uploaded by ${if (isUploader) "You" else uploaderName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (expense.canUserEdit(currentUserUid)) {
                    FilledTonalIconButton(
                        onClick = {
                            onDismiss()
                            onEditClick(expense)
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit expense")
                    }
                }
            }

            if (isUploader) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HighContrastBadge(
                        text = "Bill Total: ${SplitCalculator.formatRupees(expense.computedBillTotal())}",
                        bgColor = MaterialTheme.colorScheme.primaryContainer,
                        textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        icon = Icons.Rounded.Lock
                    )
                    HighContrastBadge(
                        text = "Edits left: ${expense.editsRemaining()}/2",
                        bgColor = extras.lockChipBg,
                        textColor = extras.lockChipText
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Excluded notice (for non-uploader removed from this bill)
            if (!isUploader && isExcluded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extras.settledCardBg, RoundedCornerShape(12.dp))
                        .border(1.dp, extras.settledCardBorder, RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        "You were removed from this bill by $uploaderName. You owe ₹0 for this entry.",
                        color = extras.settledCardTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else if (!isUploader) {
                // Strictly private view for non-uploaders: never shows others' debts
                val myShare = SplitCalculator.amountUserOwes(expense, members, currentUserUid)
                if (expense.category != ExpenseCategory.FOOD || isFrozen) {
                    val isPending = !isSettledForMe && myShare > 0.5
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isPending) extras.glowCardBg else extras.settledCardBg,
                                RoundedCornerShape(14.dp)
                            )
                            .border(
                                1.6.dp,
                                if (isPending) extras.glowCardBorder else extras.settledCardBorder,
                                RoundedCornerShape(14.dp)
                            )
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "Your Private Share",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPending) extras.glowCardSubtitle else extras.settledCardSubtitle
                        )
                        Text(
                            if (myShare <= 0.5) "₹0 — Nothing owed" else "${SplitCalculator.formatRupees(myShare)} to $uploaderName",
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (isPending) extras.glowCardTitle else extras.settledCardTitle,
                            fontWeight = FontWeight.Bold
                        )
                        HighContrastBadge(
                            text = if (isPending) "Pending Settlement" else "Settled",
                            bgColor = if (isPending) extras.glowBadgeBg else extras.settledBadgeBg,
                            textColor = if (isPending) extras.glowBadgeText else extras.settledBadgeText,
                            icon = if (isPending) Icons.Rounded.Schedule else Icons.Rounded.CheckCircle
                        )
                    }
                }
            }

            // FOOD ITEM SELECTION & FREEZE (only when category == FOOD and user is not excluded)
            if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty() && !isExcluded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isFrozen) "Your Frozen Food Selection" else "Select What You Ate",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isFrozen) {
                            HighContrastBadge(
                                text = "Frozen",
                                bgColor = extras.lockChipBg,
                                textColor = extras.lockChipText,
                                icon = Icons.Rounded.Lock
                            )
                        }
                    }

                    expense.items.forEach { item ->
                        val checked = if (isFrozen) {
                            currentUserUid in item.claimedByUids
                        } else {
                            item.id in draftSelectedIds
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (checked) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface,
                                    RoundedCornerShape(10.dp)
                                )
                                .border(
                                    1.dp,
                                    if (checked) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !isFrozen,
                                onCheckedChange = { wantChecked ->
                                    if (!isFrozen) {
                                        if (wantChecked && item.id !in draftSelectedIds) {
                                            draftSelectedIds.add(item.id)
                                        } else if (!wantChecked) {
                                            draftSelectedIds.remove(item.id)
                                        }
                                    }
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = MaterialTheme.colorScheme.primary,
                                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                                    uncheckedColor = MaterialTheme.colorScheme.outline,
                                    disabledCheckedColor = MaterialTheme.colorScheme.primary,
                                    disabledUncheckedColor = MaterialTheme.colorScheme.outlineVariant
                                )
                            )
                            Text(
                                item.name,
                                modifier = Modifier.weight(1f),
                                color = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Lock,
                                    contentDescription = "Amount locked",
                                    tint = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    SplitCalculator.formatRupees(item.price),
                                    color = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    if (expense.gstAmount > 0.0 || expense.serviceCharge > 0.0 || expense.discountAmount > 0.0) {
                        Text(
                            "Taxes/charges (GST ${SplitCalculator.formatRupees(expense.gstAmount)}, Svc ${SplitCalculator.formatRupees(expense.serviceCharge)}, Disc ${SplitCalculator.formatRupees(expense.discountAmount)}) are split proportionally with your items.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (!isFrozen) {
                        Button(
                            onClick = { showFreezeConfirm = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("OK — Freeze My Selection")
                        }
                    }
                }
            }

            // UPLOADER-ONLY CONTROLS: Smart Unclaimed Balance Alert + Per-Member Settle & Remove
            if (isUploader) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val alertMsg = foodBreakdown?.smartAlertMessage
                if (!alertMsg.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(extras.alertBg, RoundedCornerShape(12.dp))
                            .border(1.5.dp, extras.alertBorder, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = extras.alertBorder,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "Uploader-Only Check",
                                color = extras.alertText,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            alertMsg,
                            color = extras.alertText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Text(
                    "Participants (Uploader View)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                members.forEach { member ->
                    val memberExcluded = member.uid in expense.excludedMemberUids
                    val memberFrozen = member.uid in expense.frozenMemberUids
                    val memberSettled = member.uid in expense.settledMemberUids
                    val memberShare = if (memberExcluded) 0.0 else (shares[member.uid] ?: 0.0)
                    val isSelf = member.uid == currentUserUid

                    val rowStatus = when {
                        memberExcluded -> "Removed from this bill"
                        expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty() && !memberFrozen -> "Waiting for OK freeze"
                        isSelf -> "Paid this bill (your share)"
                        memberShare < MIN_MONEY_RUPEES -> "Claimed ₹0"
                        memberSettled -> "Settled"
                        else -> "Pending payment"
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                when {
                                    memberExcluded -> MaterialTheme.colorScheme.surfaceVariant
                                    !isSelf && !memberSettled && memberShare >= MIN_MONEY_RUPEES -> extras.glowCardBg
                                    memberSettled -> extras.settledCardBg
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                RoundedCornerShape(12.dp)
                            )
                            .border(
                                1.dp,
                                when {
                                    !isSelf && !memberExcluded && !memberSettled && memberShare >= MIN_MONEY_RUPEES -> extras.glowCardBorder
                                    memberSettled -> extras.settledCardBorder
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                                RoundedCornerShape(12.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isSelf) "${member.name} (You)" else member.name,
                                color = when {
                                    !isSelf && !memberExcluded && !memberSettled && memberShare >= MIN_MONEY_RUPEES -> extras.glowCardTitle
                                    memberSettled -> extras.settledCardTitle
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "$rowStatus • ${SplitCalculator.formatRupees(memberShare)}",
                                color = when {
                                    !isSelf && !memberExcluded && !memberSettled && memberShare >= MIN_MONEY_RUPEES -> extras.glowCardSubtitle
                                    memberSettled -> extras.settledCardSubtitle
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (!isSelf && !memberExcluded) {
                            if (memberShare >= MIN_MONEY_RUPEES) {
                                if (memberSettled) {
                                    HighContrastBadge(
                                        text = "Settled",
                                        bgColor = extras.settledBadgeBg,
                                        textColor = extras.settledBadgeText,
                                        icon = Icons.Rounded.CheckCircle
                                    )
                                } else {
                                    Button(
                                        onClick = { onToggleSettled(expense.id, member.uid) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = extras.glowBadgeBg,
                                            contentColor = extras.glowBadgeText
                                        )
                                    ) {
                                        Text("Settled?", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            if (expense.category == ExpenseCategory.FOOD && !memberSettled) {
                                IconButton(
                                    onClick = { memberPendingRemove = member },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.PersonRemove,
                                        contentDescription = "Remove ${member.name} from this bill",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFreezeConfirm) {
        FreezeSelectionConfirmDialog(
            selectedCount = draftSelectedIds.size,
            onConfirm = {
                showFreezeConfirm = false
                onFreezeFoodSelection(expense.id, draftSelectedIds.toSet())
            },
            onDismiss = { showFreezeConfirm = false }
        )
    }

    if (memberPendingRemove != null) {
        val target = memberPendingRemove!!
        RemoveMemberConfirmDialog(
            memberName = target.name,
            onConfirm = {
                memberPendingRemove = null
                onExcludeMember(expense.id, target.uid)
            },
            onDismiss = { memberPendingRemove = null }
        )
    }
}
