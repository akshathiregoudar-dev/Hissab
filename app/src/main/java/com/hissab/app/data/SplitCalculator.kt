package com.hissab.app.data

import kotlin.math.abs
import kotlin.math.roundToLong

object SplitCalculator {

    private const val MAX_PAISE = 1_000_000_000L

    /** Strict amount parser rejecting blank, non-finite, scientific-overflow, < ₹0.01, and > ₹1 Cr. */
    fun parsePositiveAmount(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it == 'd' || it == 'D' || it == 'f' || it == 'F' || it == 'e' || it == 'E' }) return null
        val value = trimmed.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < MIN_MONEY_RUPEES || value > MAX_MONEY_RUPEES) return null
        val paise = (value * 100.0).roundToLong()
        if (paise < 1L || paise > MAX_PAISE) return null
        return paise / 100.0
    }

    /** Strict non-negative charge parser (GST / Service Charge / Discount). */
    fun parseNonNegativeAmount(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0.0
        if (trimmed.any { it == 'd' || it == 'D' || it == 'f' || it == 'F' || it == 'e' || it == 'E' }) return null
        val value = trimmed.toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < 0.0 || value > MAX_MONEY_RUPEES) return null
        return toPaise(value) / 100.0
    }

    fun toPaise(amount: Double): Long {
        if (!amount.isFinite()) return 0L
        return (amount.coerceIn(-MAX_MONEY_RUPEES, MAX_MONEY_RUPEES) * 100.0).roundToLong()
    }

    fun fromPaise(paise: Long): Double = paise / 100.0

    /** Exact integer-paise formatting (fixes IEEE-754 .01 / .99 truncation). */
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

    private fun roundMoney(value: Double): Double = fromPaise(toPaise(value))

    fun activeMembersForExpense(expense: Expense, members: List<Member>): List<Member> {
        val excluded = expense.excludedMemberUids.toSet()
        return members
            .filter { it.uid.isNotBlank() && it.uid !in excluded }
            .distinctBy { it.uid }
    }

    /**
     * Exact integer-paise Food item-wise split with proportional GST, service charge, and discount.
     * - Deduplicates active members and claimedByUids
     * - Prevents 0.0 * Infinity = NaN
     * - Uses largest-remainder paise allocation so claimed shares never drift
     */
    fun calculateFoodBreakdown(
        expense: Expense,
        members: List<Member>
    ): FoodBreakdown {
        val activeMembers = activeMembersForExpense(expense, members)
        val activeUidSet = activeMembers.map { it.uid }.toSet()
        val memberNameByUid = members.distinctBy { it.uid }.associate { it.uid to it.name }

        val itemsSubtotalPaise = expense.items.sumOf { toPaise(sanitizeMoney(it.price)) }
        val gstPaise = toPaise(sanitizeMoney(expense.gstAmount))
        val svcPaise = toPaise(sanitizeMoney(expense.serviceCharge))
        val grossPaise = itemsSubtotalPaise + gstPaise + svcPaise
        val discountPaise = toPaise(sanitizeMoney(expense.discountAmount)).coerceAtMost(grossPaise)
        val billTotalPaise = (grossPaise - discountPaise).coerceAtLeast(0L)

        val claimedRawPaise = linkedMapOf<String, Long>()
        activeMembers.forEach { claimedRawPaise[it.uid] = 0L }
        val unclaimedItems = mutableListOf<FoodItem>()
        var unclaimedRawPaise = 0L

        expense.items.forEach { item ->
            val itemPaise = toPaise(sanitizeMoney(item.price))
            val validClaimants = item.claimedByUids
                .filter { it in activeUidSet }
                .distinct()

            if (validClaimants.isEmpty()) {
                unclaimedItems.add(item)
                unclaimedRawPaise += itemPaise
            } else {
                val base = itemPaise / validClaimants.size
                val rem = (itemPaise % validClaimants.size).toInt()
                validClaimants.forEachIndexed { idx, uid ->
                    val add = base + if (idx < rem) 1L else 0L
                    claimedRawPaise[uid] = (claimedRawPaise[uid] ?: 0L) + add
                }
            }
        }

        // Largest-remainder allocation across all claimants + unclaimed bucket so sum == billTotalPaise exactly.
        val memberSharesPaise = linkedMapOf<String, Long>()
        val unclaimedAdjustedPaise: Long

        if (itemsSubtotalPaise <= 0L || billTotalPaise <= 0L) {
            activeMembers.forEach { memberSharesPaise[it.uid] = 0L }
            unclaimedAdjustedPaise = billTotalPaise
        } else {
            val buckets = claimedRawPaise.entries.map { it.key to it.value }.toMutableList()
            buckets.add("__UNCLAIMED__" to unclaimedRawPaise)

            val floors = LongArray(buckets.size)
            val rems = DoubleArray(buckets.size)
            var allocated = 0L

            buckets.forEachIndexed { idx, (_, raw) ->
                val exact = billTotalPaise.toDouble() * (raw.toDouble() / itemsSubtotalPaise.toDouble())
                val f = exact.toLong()
                floors[idx] = f
                rems[idx] = exact - f
                allocated += f
            }

            var leftover = (billTotalPaise - allocated).toInt()
            val order = buckets.indices.sortedByDescending { rems[it] }
            var k = 0
            while (leftover > 0 && order.isNotEmpty()) {
                floors[order[k % order.size]] += 1L
                leftover--
                k++
            }

            var uPaise = 0L
            buckets.forEachIndexed { idx, (key, _) ->
                if (key == "__UNCLAIMED__") uPaise = floors[idx] else memberSharesPaise[key] = floors[idx]
            }
            unclaimedAdjustedPaise = uPaise
        }

        val memberShares = memberSharesPaise.mapValues { fromPaise(it.value) }
        val unclaimedAmount = fromPaise(unclaimedAdjustedPaise)

        val frozenSet = expense.frozenMemberUids.toSet()
        val pendingMemberUids = activeMembers
            .filter { it.uid !in frozenSet }
            .map { it.uid }

        val zeroClaimMemberUids = activeMembers
            .filter { it.uid in frozenSet && (memberSharesPaise[it.uid] ?: 0L) == 0L }
            .map { it.uid }

        val smartAlertMessage = buildSmartAlertMessage(
            unclaimedItems = unclaimedItems,
            unclaimedAmount = unclaimedAmount,
            pendingMemberUids = pendingMemberUids,
            zeroClaimMemberUids = zeroClaimMemberUids,
            memberNameByUid = memberNameByUid,
            adjMultiplier = if (itemsSubtotalPaise > 0L) billTotalPaise.toDouble() / itemsSubtotalPaise.toDouble() else 1.0
        )

        return FoodBreakdown(
            memberShares = memberShares,
            unclaimedItems = unclaimedItems,
            unclaimedAmount = unclaimedAmount,
            pendingMemberUids = pendingMemberUids,
            zeroClaimMemberUids = zeroClaimMemberUids,
            smartAlertMessage = smartAlertMessage
        )
    }

    private fun buildSmartAlertMessage(
        unclaimedItems: List<FoodItem>,
        unclaimedAmount: Double,
        pendingMemberUids: List<String>,
        zeroClaimMemberUids: List<String>,
        memberNameByUid: Map<String, String>,
        adjMultiplier: Double
    ): String? {
        if (unclaimedAmount < MIN_MONEY_RUPEES && unclaimedItems.isEmpty() && pendingMemberUids.isEmpty()) {
            return null
        }

        val parts = mutableListOf<String>()

        if (unclaimedItems.isNotEmpty() || unclaimedAmount >= MIN_MONEY_RUPEES) {
            val itemNames = unclaimedItems.joinToString(", ") {
                val estTotal = roundMoney(sanitizeMoney(it.price) * adjMultiplier)
                "${it.name} (~${formatRupees(estTotal)} incl. tax)"
            }
            if (itemNames.isNotEmpty()) {
                parts.add("Unclaimed balance: ${formatRupees(unclaimedAmount)} — nobody selected: $itemNames.")
            } else {
                parts.add("Unclaimed balance: ${formatRupees(unclaimedAmount)} remains unassigned on this bill.")
            }
        }

        if (pendingMemberUids.isNotEmpty()) {
            val names = pendingMemberUids.joinToString(", ") { memberNameByUid[it] ?: "Friend" }
            parts.add("Waiting for OK freeze from: $names.")
        }

        if (zeroClaimMemberUids.isNotEmpty() && (unclaimedAmount >= MIN_MONEY_RUPEES || unclaimedItems.isNotEmpty())) {
            val names = zeroClaimMemberUids.joinToString(", ") { memberNameByUid[it] ?: "Friend" }
            parts.add("Check with $names (locked with ₹0 claimed). If they truly didn't eat, tap Remove next to their name.")
        }

        return parts.joinToString("\n")
    }

    /**
     * Exact integer-paise equal split with remainder distribution so sum(shares) == total.
     */
    fun calculateEqualShares(
        expense: Expense,
        members: List<Member>
    ): Map<String, Double> {
        val active = activeMembersForExpense(expense, members)
        if (active.isEmpty()) return emptyMap()
        val totalPaise = toPaise(expense.computedBillTotal())
        val base = totalPaise / active.size
        val rem = (totalPaise % active.size).toInt()
        val result = linkedMapOf<String, Double>()
        active.forEachIndexed { idx, member ->
            result[member.uid] = fromPaise(base + if (idx < rem) 1L else 0L)
        }
        return result
    }

    fun calculateShares(
        expense: Expense,
        members: List<Member>
    ): Map<String, Double> {
        return if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
            calculateFoodBreakdown(expense, members).memberShares
        } else {
            calculateEqualShares(expense, members)
        }
    }

    /**
     * Returns what [userUid] privately owes to the expense payer.
     * Payer always owes 0.0 to themselves; excluded members owe 0.0.
     */
    fun amountUserOwes(
        expense: Expense,
        members: List<Member>,
        userUid: String
    ): Double {
        if (userUid == expense.effectivePayerUid) return 0.0
        if (userUid in expense.excludedMemberUids) return 0.0
        val shares = calculateShares(expense, members)
        return shares[userUid] ?: 0.0
    }

    /**
     * True when this entry should glow bright orange for [userUid].
     * Uses consistent ₹0.01 threshold so small debts are never hidden as "Settled".
     */
    fun isPendingGlowForUser(
        expense: Expense,
        members: List<Member>,
        userUid: String
    ): Boolean {
        val active = activeMembersForExpense(expense, members)
        val activeUids = active.map { it.uid }.toSet()
        val payerUid = expense.effectivePayerUid

        if (userUid != payerUid) {
            if (userUid !in activeUids) return false
            if (userUid in expense.settledMemberUids) return false
            if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
                if (userUid !in expense.frozenMemberUids) return true
            }
            return amountUserOwes(expense, members, userUid) >= MIN_MONEY_RUPEES
        }

        // Payer/uploader view
        val activeOthers = active.filter { it.uid != payerUid }
        val shares = calculateShares(expense, members)
        val settled = expense.settledMemberUids.toSet()

        val anyUnsettledMember = activeOthers.any { m ->
            val owes = shares[m.uid] ?: 0.0
            owes >= MIN_MONEY_RUPEES && m.uid !in settled
        }
        if (anyUnsettledMember) return true

        if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
            val breakdown = calculateFoodBreakdown(expense, members)
            if (breakdown.unclaimedAmount >= MIN_MONEY_RUPEES || breakdown.pendingMemberUids.isNotEmpty()) {
                return true
            }
        }
        return false
    }

    fun needsFoodPickFromUser(expense: Expense, userUid: String): Boolean {
        return expense.category == ExpenseCategory.FOOD &&
            expense.items.isNotEmpty() &&
            userUid !in expense.excludedMemberUids &&
            userUid !in expense.settledMemberUids &&
            userUid !in expense.frozenMemberUids
    }

    fun formatPrivateWhatsAppSummary(
        tripName: String,
        currentUserUid: String,
        members: List<Member>,
        expenses: List<Expense>
    ): String {
        val memberMap = members.distinctBy { it.uid }.associate { it.uid to it.name }
        val sb = StringBuilder()
        sb.appendLine("*Hissab — $tripName*")
        sb.appendLine("----------------------")
        if (expenses.isEmpty()) {
            sb.appendLine("No expenses logged yet.")
            return sb.toString().trim()
        }
        val totalTripSpend = expenses.sumOf { it.computedBillTotal() }
        sb.appendLine("Total expenses logged: ${expenses.size} (${formatRupees(totalTripSpend)})")

        val myPendingBills = expenses.filter {
            it.effectivePayerUid != currentUserUid && isPendingGlowForUser(it, members, currentUserUid)
        }
        val myUploadedOpen = expenses.filter {
            it.effectivePayerUid == currentUserUid && isPendingGlowForUser(it, members, currentUserUid)
        }

        if (myPendingBills.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("*My pending updates:*")
            myPendingBills.forEach { exp ->
                val payer = memberMap[exp.effectivePayerUid] ?: "Friend"
                if (needsFoodPickFromUser(exp, currentUserUid)) {
                    sb.appendLine("• [${exp.category.label}] ${exp.title} (by $payer) — tap app to pick items")
                } else {
                    val myShare = amountUserOwes(exp, members, currentUserUid)
                    sb.appendLine("• [${exp.category.label}] ${exp.title} (by $payer) — ${formatRupees(myShare)} pending")
                }
            }
        }

        if (myUploadedOpen.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("*Bills I uploaded (open):*")
            myUploadedOpen.forEach { exp ->
                sb.appendLine("• [${exp.category.label}] ${exp.title} — waiting for settlement in Hissab")
            }
        }

        if (myPendingBills.isEmpty() && myUploadedOpen.isEmpty()) {
            sb.appendLine()
            sb.appendLine("All clear on my end!")
        }
        return sb.toString().trim()
    }
}
