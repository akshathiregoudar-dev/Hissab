package com.hissab.app.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable

@Composable
fun ExpenseWarningDialog(
    isEdit: Boolean,
    editsRemaining: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        iconContentColor = MaterialTheme.colorScheme.primary,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
        title = { Text(if (isEdit) "Use 1 Edit Chance?" else "Double-Check Before Upload") },
        text = {
            Text(
                if (isEdit) {
                    "Double-check your details. This will use 1 of your remaining $editsRemaining edit(s) — nobody else can edit this entry, and all entered amounts remain locked."
                } else {
                    "Type and verify carefully! Only you can edit this entry (max 2 chances), and item/bill amounts lock once entered."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(if (isEdit) "Save Edit" else "Upload Expense")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Recheck", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

@Composable
fun FreezeSelectionConfirmDialog(
    selectedCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        iconContentColor = MaterialTheme.colorScheme.primary,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text("Freeze Your Selection?") },
        text = {
            Text(
                if (selectedCount == 0) {
                    "You selected 0 items (₹0). Once frozen, you can't change this choice — the uploader will see you claimed nothing."
                } else {
                    "You selected $selectedCount item(s). Once you tap Freeze, your choices are locked and cannot be edited."
                },
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("OK, Freeze")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Go Back", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

@Composable
fun RemoveMemberConfirmDialog(
    memberName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        iconContentColor = MaterialTheme.colorScheme.error,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        icon = { Icon(Icons.Rounded.PersonRemove, contentDescription = null) },
        title = { Text("Remove $memberName?") },
        text = {
            Text(
                "Removes $memberName from this expense only (not the trip). Use this when they genuinely didn't share this bill.",
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Remove")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}
