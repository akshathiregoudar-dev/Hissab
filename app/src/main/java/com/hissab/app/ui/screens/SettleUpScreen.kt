package com.hissab.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hissab.app.data.SettlementTransfer
import com.hissab.app.data.SplitCalculator

@Composable
fun SettleUpContent(
    tripName: String,
    transfers: List<SettlementTransfer>,
    onMarkSettled: (SettlementTransfer) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copiedBanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (transfers.isEmpty()) {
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
                items(transfers) { t ->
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${t.fromName} owes ${t.toName}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    "₹${"%.0f".format(t.amount)}",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (t.isSettled) {
                                AssistChip(
                                    onClick = {},
                                    label = { Text("Settled") },
                                    leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) }
                                )
                            } else {
                                FilledTonalButton(onClick = { onMarkSettled(t) }) {
                                    Text("Mark as Settled")
                                }
                            }
                        }
                    }
                }
            }
        }

        Button(
            onClick = {
                val summary = SplitCalculator.formatWhatsAppSummary(tripName, transfers)
                clipboard.setText(AnnotatedString(summary))
                copiedBanner = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (copiedBanner) "Copied for WhatsApp!" else "Copy WhatsApp Summary")
        }
    }
}
