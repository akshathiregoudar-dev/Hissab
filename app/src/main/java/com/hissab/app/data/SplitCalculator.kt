package com.hissab.app.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object SplitCalculator {

    const val MAX_AMOUNT_RUPEES = 10_000_000.0
    const val MAX_AMOUNT_PAISE = 1_000_000_000L

    private val TRIP_CODE_REGEX = Regex("^[A-Za-z0-9]{3,16}$")

    fun parseValidAmount(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val value = trimmed.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0 || value > MAX_AMOUNT_RUPEES) return null
        val paise = (value * 100.0).roundToLong()
        if (paise <= 0L || paise > MAX_AMOUNT_PAISE) return null
        return paise / 100.0
    }

    fun toPaise(amount: Double): Long {
        if (!amount.isFinite()) return 0L
        val clamped = amount.coerceIn(-MAX_AMOUNT_RUPEES, MAX_AMOUNT_RUPEES)
        return (clamped * 100.0).roundToLong()
    }

    fun fromPaise(paise: Long): Double = paise / 100.0

    /**
     * Escaped settlement key binding both UIDs (length-prefixed to avoid '_' collisions)
     * and the exact transfer amount in paise (so changed/flipped debts never stay stale-settled).
     */
    fun settlementKey(fromUid: String, toUid: String, amountPaise: Long): String {
        return "${fromUid.length}:$fromUid->${toUid.length}:$toUid@$amountPaise"
    }

    fun sanitizeTripCode(raw: String?): String? {
        val trimmed = raw?.trim() ?: return null
        return if (TRIP_CODE_REGEX.matches(trimmed)) trimmed.uppercase(Locale.US) else null
    }

    fun formatRupees(amount: Double): String {
        val paise = toPaise(amount)
        val whole = paise / 100L
        val rem = abs(paise % 100L)
        return if (rem == 0L) {
            "₹$whole"
        } else {
            val sign = if (paise < 0L && whole == 0L) "-" else ""
            "$sign₹$whole.${rem.toString().padStart(2, '0')}"
        }
    }

    /**
     * Exact integer-paise item-wise split:
     * - Deduplicates assignedMemberUids per item
     * - Rejects negative/non-finite prices, GST, service charge, and discounts
     * - Assigns unassigned items across [allMemberUids] instead of dropping them
     * - Caps discount at (subtotal + gst + serviceCharge)
     * - Distributes rounding remainder paise so shares sum exactly to the net bill total
     */
    fun calculateItemWiseShares(
        items: List<ExpenseItem>,
        gstAmount: Double,
        serviceCharge: Double,
        discountAmount: Double,
        allMemberUids: List<String> = emptyList()
    ): Map<String, Double> {
        val safeGst = if (gstAmount.isFinite() && gstAmount >= 0.0) toPaise(gstAmount) else 0L
        val safeService = if (serviceCharge.isFinite() && serviceCharge >= 0.0) toPaise(serviceCharge) else 0L
        val safeDiscount = if (discountAmount.isFinite() && discountAmount >= 0.0) toPaise(discountAmount) else 0L

        val fallbackMembers = allMemberUids.filter { it.isNotBlank() }.distinct()
        val rawSubtotalsPaise = linkedMapOf<String, Long>()

        items.forEach { item ->
            if (!item.price.isFinite() || item.price <= 0.0) return@forEach
            val itemPaise = toPaise(item.price)
            if (itemPaise <= 0L) return@forEach

            val assignees = item.assignedMemberUids
                .filter { it.isNotBlank() }
                .distinct()
                .ifEmpty { fallbackMembers }

            if (assignees.isEmpty()) return@forEach

            val base = itemPaise / assignees.size
            val rem = (itemPaise % assignees.size).toInt()
            assignees.forEachIndexed { idx, uid ->
                val share = base + if (idx < rem) 1L else 0L
                rawSubtotalsPaise[uid] = (rawSubtotalsPaise[uid] ?: 0L) + share
            }
        }

        val totalSubtotalPaise = rawSubtotalsPaise.values.sum()
        if (totalSubtotalPaise <= 0L) return emptyMap()

        val grossTotalPaise = totalSubtotalPaise + safeGst + safeService
        val effectiveDiscountPaise = safeDiscount.coerceAtMost(grossTotalPaise)
        val netTotalPaise = grossTotalPaise - effectiveDiscountPaise
        if (netTotalPaise <= 0L) {
            return rawSubtotalsPaise.keys.associateWith { 0.0 }
        }

        // Largest-remainder distribution in integer paise so sum == netTotalPaise exactly.
        val entries = rawSubtotalsPaise.entries.toList()
        val floors = LongArray(entries.size)
        val remainders = DoubleArray(entries.size)
        var allocated = 0L

        entries.forEachIndexed { idx, (_, subtotal) ->
            val exact = netTotalPaise.toDouble() * (subtotal.toDouble() / totalSubtotalPaise.toDouble())
            val floorVal = exact.toLong()
            floors[idx] = floorVal
            remainders[idx] = exact - floorVal
            allocated += floorVal
        }

        var leftover = (netTotalPaise - allocated).toInt()
        val order = entries.indices.sortedByDescending { remainders[it] }
        var k = 0
        while (leftover > 0 && order.isNotEmpty()) {
            floors[order[k % order.size]] += 1L
            leftover--
            k++
        }

        val result = linkedMapOf<String, Double>()
        entries.forEachIndexed { idx, (uid, _) ->
            result[uid] = fromPaise(floors[idx])
        }
        return result
    }

    /**
     * Exact integer-paise balance calculation:
     * - Deduplicates members by uid
     * - Skips pending unparsed bills, invalid/non-finite/non-positive amounts
     * - Skips expenses whose paidByUid is missing/not in members (prevents phantom creditors)
     * - Distributes division remainder paise deterministically so sum(balances) == 0 exactly
     */
    fun computeNetBalances(
        members: List<Member>,
        expenses: List<Expense>
    ): Map<String, Double> {
        return computeNetBalancesPaise(members, expenses).mapValues { fromPaise(it.value) }
    }

    fun computeNetBalancesPaise(
        members: List<Member>,
        expenses: List<Expense>
    ): Map<String, Long> {
        val uniqueMembers = members.filter { it.uid.isNotBlank() }.distinctBy { it.uid }
        if (uniqueMembers.isEmpty()) return emptyMap()

        val validUids = uniqueMembers.map { it.uid }.toSet()
        val balances = linkedMapOf<String, Long>()
        uniqueMembers.forEach { balances[it.uid] = 0L }

        expenses.forEach { expense ->
            if (expense.status == BillSyncStatus.PENDING_WIFI_PARSE ||
                expense.status == BillSyncStatus.SYNCING ||
                expense.status == BillSyncStatus.FAILED
            ) return@forEach
            if (!expense.totalAmount.isFinite() || expense.totalAmount <= 0.0) return@forEach
            if (expense.paidByUid !in validUids) return@forEach

            val totalPaise = toPaise(expense.totalAmount)
            if (totalPaise <= 0L) return@forEach

            val baseShare = totalPaise / uniqueMembers.size
            val remainder = (totalPaise % uniqueMembers.size).toInt()
            uniqueMembers.forEachIndexed { idx, member ->
                val share = baseShare + if (idx < remainder) 1L else 0L
                balances[member.uid] = (balances[member.uid] ?: 0L) - share
            }
            balances[expense.paidByUid] = (balances[expense.paidByUid] ?: 0L) + totalPaise
        }
        return balances
    }

    /**
     * Exact integer-paise debt simplification with 1-paisa precision (no ₹0.50 write-off).
     */
    fun simplifyDebts(
        members: Map<String, String>,
        netBalances: Map<String, Double>
    ): List<SettlementTransfer> {
        val paiseMap = netBalances.mapValues { toPaise(it.value) }
        return simplifyDebtsPaise(members, paiseMap)
    }

    fun simplifyDebtsPaise(
        members: Map<String, String>,
        netBalancesPaise: Map<String, Long>
    ): List<SettlementTransfer> {
        val debtors = netBalancesPaise
            .filter { it.value < 0L }
            .map { it.key to abs(it.value) }
            .sortedByDescending { it.second }
            .toMutableList()
        val creditors = netBalancesPaise
            .filter { it.value > 0L }
            .map { it.key to it.value }
            .sortedByDescending { it.second }
            .toMutableList()

        val transfers = mutableListOf<SettlementTransfer>()
        var i = 0
        var j = 0

        while (i < debtors.size && j < creditors.size) {
            val (debtorUid, debtPaise) = debtors[i]
            val (creditorUid, creditPaise) = creditors[j]
            val settledPaise = minOf(debtPaise, creditPaise)

            if (settledPaise > 0L) {
                transfers.add(
                    SettlementTransfer(
                        fromUid = debtorUid,
                        fromName = members[debtorUid] ?: "Unknown ($debtorUid)",
                        toUid = creditorUid,
                        toName = members[creditorUid] ?: "Unknown ($creditorUid)",
                        amount = fromPaise(settledPaise),
                        amountPaise = settledPaise
                    )
                )
            }

            debtors[i] = debtorUid to (debtPaise - settledPaise)
            creditors[j] = creditorUid to (creditPaise - settledPaise)
            if (debtors[i].second == 0L) i++
            if (creditors[j].second == 0L) j++
        }
        return transfers
    }

    fun formatWhatsAppSummary(
        tripName: String,
        transfers: List<SettlementTransfer>,
        hasExpenses: Boolean = transfers.isNotEmpty()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("*Hissab — $tripName Settlement*")
        sb.appendLine("----------------------")
        when {
            !hasExpenses -> sb.appendLine("No expenses logged yet.")
            transfers.isEmpty() -> sb.appendLine("Everyone is settled up!")
            else -> transfers.forEach { t ->
                val status = if (t.isSettled) " [SETTLED]" else ""
                sb.appendLine("• ${t.fromName} → ${t.toName}: ${formatRupees(t.amount)}$status")
            }
        }
        return sb.toString().trim()
    }
}
