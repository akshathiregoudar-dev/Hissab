package com.hissab.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.SettlementTransfer
import com.hissab.app.data.SplitCalculator
import kotlinx.coroutines.delay

@Composable
fun SettleUpContent(
    tripName: String,
    hasExpenses: Boolean,
    transfers: List<SettlementTransfer>,
    onMarkSettled: (SettlementTransfer) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copiedBanner by remember { mutableStateOf(false) }
    var confirmTransfer by remember { mutableStateOf<SettlementTransfer?>(null) }

    // Reset stale "Copied for WhatsApp!" banner when transfers change or after 2.5s.
    LaunchedEffect(transfers) {
        copiedBanner = false
    }
    LaunchedEffect(copiedBanner) {
        if (copiedBanner) {
            delay(2500L)
            copiedBanner = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasExpenses) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No expenses added yet. Log a trip expense to calculate settlements.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (transfers.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("Everyone is settled up!", style = MaterialTheme.typography.titleMedium)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = transfers,
                    key = { SplitCalculator.settlementKey(it.fromUid, it.toUid, it.amountPaise) }
                ) { t ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${t.fromName} owes ${t.toName}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        SplitCalculator.formatRupees(t.amount),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (t.isSettled) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f))
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Settled",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            "Settled",
                                            color = MaterialTheme.colorScheme.secondary,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            if (!t.isSettled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    FilledTonalButton(onClick = { confirmTransfer = t }) {
                                        Text("Mark as Settled")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val summaryText = remember(tripName, transfers, hasExpenses) {
            SplitCalculator.formatWhatsAppSummary(tripName, transfers, hasExpenses = hasExpenses)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                enabled = hasExpenses,
                onClick = {
                    clipboard.setText(AnnotatedString(summaryText))
                    copiedBanner = true
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (copiedBanner) "Copied!" else "Copy Summary")
            }

            OutlinedButton(
                enabled = hasExpenses,
                onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, summaryText)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Settlement"))
                }
            ) {
                Icon(Icons.Rounded.Share, contentDescription = "Share Summary")
                Spacer(Modifier.width(4.dp))
                Text("Share")
            }
        }
    }

    confirmTransfer?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmTransfer = null },
            title = { Text("Confirm Settlement") },
            text = {
                Text("Mark ${target.fromName} → ${target.toName} (${SplitCalculator.formatRupees(target.amount)}) as settled? You can undo from the banner right after.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmTransfer = null
                        onMarkSettled(target)
                    }
                ) {
                    Text("Mark Settled")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmTransfer = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
