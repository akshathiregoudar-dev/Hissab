package com.hissab.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.window.DialogProperties
import com.hissab.app.data.*
import com.hissab.app.ui.components.icon
import com.hissab.app.ui.components.readableTextFieldColors
import com.hissab.app.ui.theme.HissabTheme
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditExpenseDialog(
    existing: Expense?,
    tripCode: String,
    currentUserUid: String,
    isScanning: Boolean,
    scanError: String?,
    scannedFoodPayload: ParsedBillResult.FoodSuccess?,
    scannedFuelPayload: ParsedBillResult.FuelSuccess?,
    onClearScanFeedback: () -> Unit,
    onConsumeScanPayloads: () -> Unit,
    onLaunchCameraScan: (ExpenseCategory) -> Unit,
    onDismiss: () -> Unit,
    onPrepareSave: (Expense) -> Unit
) {
    val isEdit = existing != null
    val extras = HissabTheme.extras

    var category by remember(existing?.id) { mutableStateOf(existing?.category ?: ExpenseCategory.FOOD) }
    var title by remember(existing?.id) { mutableStateOf(existing?.title ?: "") }
    var totalAmountText by remember(existing?.id) {
        mutableStateOf(existing?.totalAmount?.takeIf { it > 0.0 }?.let { stripTrailingZero(it) } ?: "")
    }
    var amountLocked by remember(existing?.id) { mutableStateOf(isEdit && (existing?.amountLocked == true)) }
    var aiScannedFlag by remember(existing?.id) { mutableStateOf(existing?.aiScanned == true) }

    // Food item-wise state
    val foodItems = remember(existing?.id) {
        mutableStateListOf<FoodItem>().apply {
            if (existing != null) addAll(existing.items)
        }
    }
    var newItemName by remember { mutableStateOf("") }
    var newItemPrice by remember { mutableStateOf("") }

    var gstText by remember(existing?.id) {
        mutableStateOf(existing?.gstAmount?.takeIf { it > 0.0 }?.let { stripTrailingZero(it) } ?: "")
    }
    var serviceText by remember(existing?.id) {
        mutableStateOf(existing?.serviceCharge?.takeIf { it > 0.0 }?.let { stripTrailingZero(it) } ?: "")
    }
    var discountText by remember(existing?.id) {
        mutableStateOf(existing?.discountAmount?.takeIf { it > 0.0 }?.let { stripTrailingZero(it) } ?: "")
    }
    // Locked per field, so a charge the AI missed can still be typed in
    var gstLocked by remember(existing?.id) { mutableStateOf(isEdit) }
    var serviceLocked by remember(existing?.id) { mutableStateOf(isEdit) }
    var discountLocked by remember(existing?.id) { mutableStateOf(isEdit) }
    var validationError by remember { mutableStateOf<String?>(null) }

    // Apply AI Food scan payload once received (replace previous draft to avoid duplicate items!)
    LaunchedEffect(scannedFoodPayload) {
        if (scannedFoodPayload != null) {
            category = ExpenseCategory.FOOD
            if (title.isBlank()) title = scannedFoodPayload.title
            foodItems.clear()
            foodItems.addAll(scannedFoodPayload.items.map { it.copy(isLocked = true) })
            gstText = if (scannedFoodPayload.gstAmount > 0.0) stripTrailingZero(scannedFoodPayload.gstAmount) else ""
            gstLocked = scannedFoodPayload.gstAmount > 0.0
            serviceText = if (scannedFoodPayload.serviceCharge > 0.0) stripTrailingZero(scannedFoodPayload.serviceCharge) else ""
            serviceLocked = scannedFoodPayload.serviceCharge > 0.0
            discountText = if (scannedFoodPayload.discountAmount > 0.0) stripTrailingZero(scannedFoodPayload.discountAmount) else ""
            discountLocked = scannedFoodPayload.discountAmount > 0.0
            aiScannedFlag = true
            amountLocked = true
            validationError = null
            onConsumeScanPayloads()
        }
    }

    // Apply AI Fuel scan payload once received (photo already deleted!)
    LaunchedEffect(scannedFuelPayload) {
        if (scannedFuelPayload != null) {
            category = ExpenseCategory.FUEL
            if (title.isBlank()) title = scannedFuelPayload.title
            totalAmountText = stripTrailingZero(scannedFuelPayload.totalAmount)
            amountLocked = true
            aiScannedFlag = true
            validationError = null
            onConsumeScanPayloads()
        }
    }

    val gstVal = SplitCalculator.parseNonNegativeAmount(gstText) ?: 0.0
    val svcVal = SplitCalculator.parseNonNegativeAmount(serviceText) ?: 0.0
    val discVal = SplitCalculator.parseNonNegativeAmount(discountText) ?: 0.0
    val foodComputedTotal = (foodItems.sumOf { sanitizeMoney(it.price) } + gstVal + svcVal - discVal).coerceAtLeast(0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        // A stray tap beside the form must not throw away everything typed
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (isEdit) "Edit Expense" else "Add Expense",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                // Camera icon visible ONLY for Food & Fuel (and never for Stay or editing locked bills)
                if (!isEdit && (category == ExpenseCategory.FOOD || category == ExpenseCategory.FUEL)) {
                    FilledTonalIconButton(
                        onClick = {
                            onClearScanFeedback()
                            onLaunchCameraScan(category)
                        },
                        enabled = !isScanning,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            Icons.Rounded.CameraAlt,
                            contentDescription = "Scan bill with camera"
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Category Selector (locked when editing, scrollable on narrow screens)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpenseCategory.entries.forEach { cat ->
                        val selected = category == cat
                        FilterChip(
                            selected = selected,
                            enabled = !isEdit,
                            onClick = {
                                category = cat
                                // A scanned fuel total must not follow into Stay; clear AI badge on category change
                                if (cat != category && aiScannedFlag) {
                                    aiScannedFlag = false
                                }
                                if (cat == ExpenseCategory.STAY && amountLocked) {
                                    totalAmountText = ""
                                    amountLocked = false
                                }
                                validationError = null
                                onClearScanFeedback()
                            },
                            label = {
                                Text(
                                    cat.label,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    cat.icon(),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            },
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = !isEdit,
                                selected = selected,
                                borderColor = MaterialTheme.colorScheme.outline,
                                selectedBorderColor = MaterialTheme.colorScheme.primary
                            ),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                containerColor = MaterialTheme.colorScheme.surface,
                                disabledSelectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                disabledLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                // Scan-only explanation for Food & Fuel
                if (!isEdit && (category == ExpenseCategory.FOOD || category == ExpenseCategory.FUEL)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            if (category == ExpenseCategory.FOOD) {
                                "Tap camera icon to scan bill. Photo is read & deleted instantly (never stored)."
                            } else {
                                "Tap camera icon to pull fuel total. Photo is deleted right after reading."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isScanning) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(extras.alertBg, RoundedCornerShape(10.dp))
                            .border(1.dp, extras.alertBorder, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = extras.alertBorder
                        )
                        Text(
                            "Reading receipt with AI… photo already discarded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extras.alertText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!scanError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            scanError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                // Title / Place Name
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = {
                        Text(
                            when (category) {
                                ExpenseCategory.FOOD -> "Restaurant / Stop name"
                                ExpenseCategory.FUEL -> "Petrol pump / Fuel note"
                                ExpenseCategory.STAY -> "Place of stay"
                            }
                        )
                    },
                    singleLine = true,
                    colors = readableTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                // Category-specific Entry Controls
                when (category) {
                    ExpenseCategory.FOOD -> {
                        Text(
                            "Food Items (amounts lock once added)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        // Existing / scanned locked item rows
                        if (foodItems.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                foodItems.forEachIndexed { idx, item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                extras.lockChipBg,
                                                RoundedCornerShape(10.dp)
                                            )
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            item.name,
                                            modifier = Modifier.weight(1f),
                                            color = extras.lockChipText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Icon(
                                            Icons.Rounded.Lock,
                                            contentDescription = "Locked amount",
                                            tint = extras.lockChipText,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            SplitCalculator.formatRupees(item.price),
                                            color = extras.lockChipText,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        // Remove by stable item.id (prevents stale-index crash on double-tap)
                                        if (!isEdit) {
                                            IconButton(
                                                onClick = {
                                                    foodItems.removeAll { it.id == item.id }
                                                    aiScannedFlag = false
                                                },
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Remove draft item",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Add new food item manually (allowed on new bill; locked once uploaded)
                        if (!isEdit) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newItemName,
                                    onValueChange = { newItemName = it },
                                    label = { Text("Dish") },
                                    singleLine = true,
                                    colors = readableTextFieldColors(),
                                    modifier = Modifier.weight(1.4f)
                                )
                                OutlinedTextField(
                                    value = newItemPrice,
                                    onValueChange = { newItemPrice = it },
                                    label = { Text("₹") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    colors = readableTextFieldColors(),
                                    modifier = Modifier.weight(0.9f)
                                )
                                FilledTonalIconButton(
                                    onClick = {
                                        val cleanName = newItemName.trim().take(60)
                                        val price = SplitCalculator.parsePositiveAmount(newItemPrice)
                                        if (cleanName.isNotEmpty() && price != null) {
                                            foodItems.add(
                                                FoodItem(
                                                    id = UUID.randomUUID().toString(),
                                                    name = cleanName,
                                                    price = price,
                                                    isLocked = true
                                                )
                                            )
                                            aiScannedFlag = false
                                            newItemName = ""
                                            newItemPrice = ""
                                            validationError = null
                                        } else {
                                            validationError = "Enter a dish name and valid amount (₹0.01–₹1,00,00,000)."
                                        }
                                    },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Add food item")
                                }
                            }
                        }

                        // Optional GST / Service / Discount (read-only if locked)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = gstText,
                                onValueChange = { if (!gstLocked) gstText = it },
                                readOnly = gstLocked,
                                label = { Text("GST ₹") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = if (gstLocked && gstVal > 0.0) {
                                    { Icon(Icons.Rounded.Lock, "GST locked", modifier = Modifier.size(14.dp)) }
                                } else null,
                                colors = readableTextFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = serviceText,
                                onValueChange = { if (!serviceLocked) serviceText = it },
                                readOnly = serviceLocked,
                                label = { Text("Svc ₹") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = if (serviceLocked && svcVal > 0.0) {
                                    { Icon(Icons.Rounded.Lock, "Service charge locked", modifier = Modifier.size(14.dp)) }
                                } else null,
                                colors = readableTextFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = discountText,
                                onValueChange = { if (!discountLocked) discountText = it },
                                readOnly = discountLocked,
                                label = { Text("Disc ₹") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = if (discountLocked && discVal > 0.0) {
                                    { Icon(Icons.Rounded.Lock, "Discount locked", modifier = Modifier.size(14.dp)) }
                                } else null,
                                colors = readableTextFieldColors(),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Total readout
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Total Bill (locked)",
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                SplitCalculator.formatRupees(foodComputedTotal),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            "Uploading notifies everyone to pick what they ate and hit OK.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    ExpenseCategory.FUEL, ExpenseCategory.STAY -> {
                        OutlinedTextField(
                            value = totalAmountText,
                            onValueChange = { if (!amountLocked) totalAmountText = it },
                            readOnly = amountLocked,
                            label = {
                                Text(if (amountLocked) "Amount (₹) • Locked" else "Amount (₹)")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            trailingIcon = if (amountLocked) {
                                {
                                    Icon(
                                        Icons.Rounded.Lock,
                                        contentDescription = "Locked amount",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else null,
                            supportingText = {
                                Text(
                                    if (amountLocked) {
                                        "Amount is locked and cannot be edited."
                                    } else {
                                        "Divided equally across the trip • No item-selection alert."
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            colors = readableTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (!validationError.isNullOrBlank()) {
                    Text(
                        validationError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isScanning,
                onClick = {
                    val cleanTitle = title.trim().ifBlank {
                        when (category) {
                            ExpenseCategory.FOOD -> "Food Bill"
                            ExpenseCategory.FUEL -> "Fuel Refill"
                            ExpenseCategory.STAY -> "Stay"
                        }
                    }

                    if (category == ExpenseCategory.FOOD) {
                        if (!isEdit && (newItemName.isNotBlank() || newItemPrice.isNotBlank())) {
                            validationError = "You typed a dish but haven't added it. Tap + or clear both boxes."
                            return@Button
                        }
                        val badCharge = !isEdit && listOf(gstText, serviceText, discountText).any {
                            SplitCalculator.parseNonNegativeAmount(it) == null
                        }
                        if (badCharge) {
                            validationError = "GST, Svc and Disc must be plain numbers between 0 and ₹1,00,00,000."
                            return@Button
                        }
                        if (foodItems.isEmpty()) {
                            validationError = "Add at least one food item (via camera scan or manually)."
                            return@Button
                        }
                        val gross = foodItems.sumOf { sanitizeMoney(it.price) } + gstVal + svcVal
                        if (!isEdit && discVal >= gross) {
                            validationError = "Discount must be less than the bill total."
                            return@Button
                        }
                        val finalTotal = (gross - discVal).coerceAtLeast(0.0)
                        if (!finalTotal.isFinite() || finalTotal < MIN_MONEY_RUPEES) {
                            validationError = "Final bill total must be at least ₹0.01."
                            return@Button
                        }
                        val saved = existing?.copy(
                            title = cleanTitle
                            // Amounts, items, GST/svc/discount remain strictly immutable on edit!
                        ) ?: Expense(
                            id = UUID.randomUUID().toString(),
                            tripCode = tripCode,
                            title = cleanTitle,
                            category = ExpenseCategory.FOOD,
                            paidByUid = currentUserUid,
                            createdByUid = currentUserUid,
                            totalAmount = finalTotal,
                            amountLocked = true,
                            gstAmount = gstVal,
                            serviceCharge = svcVal,
                            discountAmount = discVal,
                            items = foodItems.map { it.copy(isLocked = true) },
                            aiScanned = aiScannedFlag
                        )
                        onPrepareSave(saved)
                    } else {
                        val amt = if (isEdit) existing!!.totalAmount else SplitCalculator.parsePositiveAmount(totalAmountText)
                        if (amt == null || amt < MIN_MONEY_RUPEES || !amt.isFinite()) {
                            validationError = "Enter a valid amount between ₹0.01 and ₹1,00,00,000."
                            return@Button
                        }
                        val saved = existing?.copy(
                            title = cleanTitle
                            // Amount stays strictly immutable on edit!
                        ) ?: Expense(
                            id = UUID.randomUUID().toString(),
                            tripCode = tripCode,
                            title = cleanTitle,
                            category = category,
                            paidByUid = currentUserUid,
                            createdByUid = currentUserUid,
                            totalAmount = amt,
                            amountLocked = true,
                            aiScanned = aiScannedFlag && category == ExpenseCategory.FUEL
                        )
                        onPrepareSave(saved)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

private fun stripTrailingZero(value: Double): String {
    if (!value.isFinite()) return ""
    val paise = SplitCalculator.toPaise(value)
    val whole = paise / 100L
    val rem = kotlin.math.abs(paise % 100L)
    return if (rem == 0L) whole.toString() else "$whole.${rem.toString().padStart(2, '0')}"
}
