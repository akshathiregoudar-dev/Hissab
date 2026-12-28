package com.hissab.app.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
fun ExpenseWarningDialog(
    isEdit: Boolean,
    editsRemaining: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var submitted by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!submitted) onDismiss() },
        icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
        title = { Text(if (isEdit) "Use 1 Edit Chance?" else "Double-Check Entry") },
        text = {
            Text(
                if (isEdit) {
                    "Check amounts carefully before saving. You have $editsRemaining edit(s) left for this bill—nobody else can change it."
                } else {
                    "Verify the bill photo and amount before uploading. Only you can edit this entry, and you only get 2 chances."
                }
            )
        },
        confirmButton = {
            Button(
                enabled = !submitted,
                onClick = {
                    if (!submitted) {
                        submitted = true
                        onConfirm()
                    }
                }
            ) {
                Text(if (isEdit) "Save Edit" else "Upload Expense")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !submitted,
                onClick = onDismiss
            ) {
                Text("Recheck")
            }
        }
    )
}
