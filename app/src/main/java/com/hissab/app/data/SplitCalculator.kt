package com.hissab.app.data

import kotlin.math.abs
import kotlin.math.roundToLong

object SplitCalculator {

    fun calculateItemWiseShares(
        items: List<ExpenseItem>,
        gstAmount: Double,
        serviceCharge: Double,
        discountAmount: Double
    ): Map<String, Double> {
        val rawSubtotals = mutableMapOf<String, Double>()
        items.forEach { item ->
            if (item.assignedMemberUids.isEmpty()) return@forEach
            val perPerson = item.price / item.assignedMemberUids.size
            item.assignedMemberUids.forEach { uid ->
                rawSubtotals[uid] = (rawSubtotals[uid] ?: 0.0) + perPerson
            }
        }

        val totalSubtotal = rawSubtotals.values.sum()
        if (totalSubtotal <= 0.0) return emptyMap()

        val netAdjustment = gstAmount + serviceCharge - discountAmount
        return rawSubtotals.mapValues { (_, subtotal) ->
            val ratio = subtotal / totalSubtotal
            ((subtotal + netAdjustment * ratio) * 100.0).roundToLong() / 100.0
        }
    }

    fun computeNetBalances(
        members: List<Member>,
        expenses: List<Expense>
    ): Map<String, Double> {
        if (members.isEmpty()) return emptyMap()
        val balances = members.associate { it.uid to 0.0 }.toMutableMap()
        expenses.forEach { expense ->
            if (expense.totalAmount <= 0.0) return@forEach
            val share = expense.totalAmount / members.size
            members.forEach { member ->
                balances[member.uid] = (balances[member.uid] ?: 0.0) - share
            }
            balances[expense.paidByUid] = (balances[expense.paidByUid] ?: 0.0) + expense.totalAmount
        }
        return balances
    }

    fun simplifyDebts(
        members: Map<String, String>,
        netBalances: Map<String, Double>
    ): List<SettlementTransfer> {
        val debtors = netBalances.filter { it.value < -0.5 }
            .map { it.key to abs(it.value) }.toMutableList()
        val creditors = netBalances.filter { it.value > 0.5 }
            .map { it.key to it.value }.toMutableList()

        val transfers = mutableListOf<SettlementTransfer>()
        var i = 0
        var j = 0

        while (i < debtors.size && j < creditors.size) {
            val (debtorUid, debtAmt) = debtors[i]
            val (creditorUid, creditAmt) = creditors[j]
            val settledAmt = minOf(debtAmt, creditAmt)

            transfers.add(
                SettlementTransfer(
                    fromUid = debtorUid,
                    fromName = members[debtorUid] ?: "Friend",
                    toUid = creditorUid,
                    toName = members[creditorUid] ?: "Friend",
                    amount = (settledAmt * 100.0).roundToLong() / 100.0
                )
            )

            debtors[i] = debtorUid to (debtAmt - settledAmt)
            creditors[j] = creditorUid to (creditAmt - settledAmt)
            if (debtors[i].second < 0.5) i++
            if (creditors[j].second < 0.5) j++
        }
        return transfers
    }

    fun formatWhatsAppSummary(
        tripName: String,
        transfers: List<SettlementTransfer>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("*Hissab — $tripName Settlement*")
        sb.appendLine("----------------------")
        if (transfers.isEmpty()) {
            sb.appendLine("Everyone is settled up!")
        } else {
            transfers.forEach { t ->
                val status = if (t.isSettled) " [SETTLED]" else ""
                sb.appendLine("• ${t.fromName} → ${t.toName}: ₹${"%.0f".format(t.amount)}$status")
            }
        }
        return sb.toString().trim()
    }
}
