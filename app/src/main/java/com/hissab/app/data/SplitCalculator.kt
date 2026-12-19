package com.hissab.app.data

import java.util.Locale
import kotlin.math.roundToLong

object SplitCalculator {

    fun formatRupees(amount: Double): String {
        val rounded = (amount * 100.0).roundToLong() / 100.0
        return if (kotlin.math.abs(rounded - rounded.roundToLong()) < 0.01) {
            "₹${rounded.roundToLong()}"
        } else {
            "₹${String.format(Locale.US, "%.2f", rounded)}"
        }
    }

    private fun roundMoney(value: Double): Double =
        (value * 100.0).roundToLong() / 100.0

    fun activeMembersForExpense(expense: Expense, members: List<Member>): List<Member> {
        val excluded = expense.excludedMemberUids.toSet()
        return members.filter { it.uid !in excluded }
    }

    /**
     * Food item-wise split with proportional GST, service charge, and discount.
     * Shared dishes divide equally among all active (non-excluded) claimants.
     * Also computes uploader-only unclaimed balance & suspect hints.
     */
    fun calculateFoodBreakdown(
        expense: Expense,
        members: List<Member>
    ): FoodBreakdown {
        val activeMembers = activeMembersForExpense(expense, members)
        val activeUidSet = activeMembers.map { it.uid }.toSet()
        val memberNameByUid = members.associate { it.uid to it.name }

        val itemsSubtotal = expense.foodItemsSubtotal()
        val netAdjustment = expense.gstAmount + expense.serviceCharge - expense.discountAmount
        val adjRatio = if (itemsSubtotal > 0.0) netAdjustment / itemsSubtotal else 0.0
        val billTotal = expense.computedBillTotal()

        val rawSubtotals = activeMembers.associate { it.uid to 0.0 }.toMutableMap()
        val unclaimedItems = mutableListOf<FoodItem>()

        expense.items.forEach { item ->
            val validClaimants = item.claimedByUids
                .filter { it in activeUidSet }
                .distinct()

            if (validClaimants.isEmpty()) {
                unclaimedItems.add(item)
            } else {
                val perPerson = item.price / validClaimants.size
                validClaimants.forEach { uid ->
                    rawSubtotals[uid] = (rawSubtotals[uid] ?: 0.0) + perPerson
                }
            }
        }

        val memberShares = rawSubtotals.mapValues { (_, subtotal) ->
            roundMoney((subtotal * (1.0 + adjRatio)).coerceAtLeast(0.0))
        }

        val totalClaimedWithTax = memberShares.values.sum()
        val unclaimedAmount = roundMoney((billTotal - totalClaimedWithTax).coerceAtLeast(0.0))

        val frozenSet = expense.frozenMemberUids.toSet()
        val pendingMemberUids = activeMembers
            .filter { it.uid !in frozenSet }
            .map { it.uid }

        val zeroClaimMemberUids = activeMembers
            .filter { it.uid in frozenSet && (memberShares[it.uid] ?: 0.0) < 0.01 }
            .map { it.uid }

        val smartAlertMessage = buildSmartAlertMessage(
            unclaimedItems = unclaimedItems,
            unclaimedAmount = unclaimedAmount,
            pendingMemberUids = pendingMemberUids,
            zeroClaimMemberUids = zeroClaimMemberUids,
            memberNameByUid = memberNameByUid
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
        memberNameByUid: Map<String, String>
    ): String? {
        if (unclaimedAmount < 0.5 && unclaimedItems.isEmpty() && pendingMemberUids.isEmpty()) {
            return null
        }

        val parts = mutableListOf<String>()

        if (unclaimedItems.isNotEmpty() || unclaimedAmount >= 0.5) {
            val itemNames = unclaimedItems.joinToString(", ") {
                "${it.name} (${formatRupees(it.price)})"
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

        if (zeroClaimMemberUids.isNotEmpty() && (unclaimedAmount >= 0.5 || unclaimedItems.isNotEmpty())) {
            val names = zeroClaimMemberUids.joinToString(", ") { memberNameByUid[it] ?: "Friend" }
            parts.add("Check with $names (locked with ₹0 claimed). If they truly didn't eat, tap Remove next to their name.")
        }

        return parts.joinToString("\n")
    }

    /**
     * Equal split for Fuel & Stay (and Food fallback if a Food expense has no item rows).
     */
    fun calculateEqualShares(
        expense: Expense,
        members: List<Member>
    ): Map<String, Double> {
        val active = activeMembersForExpense(expense, members)
        if (active.isEmpty()) return emptyMap()
        val total = expense.computedBillTotal()
        val perPerson = roundMoney(total / active.size)
        return active.associate { it.uid to perPerson }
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
     * Returns what [userUid] privately owes to the expense uploader.
     * Uploader always owes 0.0 to themselves; excluded members owe 0.0.
     */
    fun amountUserOwes(
        expense: Expense,
        members: List<Member>,
        userUid: String
    ): Double {
        if (userUid == expense.createdByUid) return 0.0
        if (userUid in expense.excludedMemberUids) return 0.0
        val shares = calculateShares(expense, members)
        return shares[userUid] ?: 0.0
    }

    /**
     * True when this entry should glow bright orange for [userUid].
     * - For non-uploader: owes > ₹0.50 and not marked settled (or Food not frozen yet).
     * - For uploader: at least one active other member owes > ₹0.50 and isn't settled,
     *   or (Food) there's still an unclaimed balance / member waiting to pick.
     */
    fun isPendingGlowForUser(
        expense: Expense,
        members: List<Member>,
        userUid: String
    ): Boolean {
        if (userUid != expense.createdByUid) {
            if (userUid in expense.excludedMemberUids) return false
            if (userUid in expense.settledMemberUids) return false
            if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
                if (userUid !in expense.frozenMemberUids) return true
            }
            return amountUserOwes(expense, members, userUid) > 0.5
        }

        // Uploader view
        val activeOthers = activeMembersForExpense(expense, members)
            .filter { it.uid != expense.createdByUid }
        val shares = calculateShares(expense, members)
        val settled = expense.settledMemberUids.toSet()

        val anyUnsettledMember = activeOthers.any { m ->
            val owes = shares[m.uid] ?: 0.0
            owes > 0.5 && m.uid !in settled
        }

        if (anyUnsettledMember) return true

        if (expense.category == ExpenseCategory.FOOD && expense.items.isNotEmpty()) {
            val breakdown = calculateFoodBreakdown(expense, members)
            if (breakdown.unclaimedAmount >= 0.5 || breakdown.pendingMemberUids.isNotEmpty()) {
                return true
            }
        }
        return false
    }

    fun needsFoodPickFromUser(expense: Expense, userUid: String): Boolean {
        return expense.category == ExpenseCategory.FOOD &&
            expense.items.isNotEmpty() &&
            userUid !in expense.excludedMemberUids &&
            userUid !in expense.frozenMemberUids
    }

    /**
     * Generates a polite, privacy-respecting WhatsApp summary from [currentUserUid]'s view.
     * Never exposes other members' private debts publicly.
     */
    fun formatPrivateWhatsAppSummary(
        tripName: String,
        currentUserUid: String,
        members: List<Member>,
        expenses: List<Expense>
    ): String {
        val memberMap = members.associate { it.uid to it.name }
        val sb = StringBuilder()
        sb.appendLine("*Hissab — $tripName*")
        sb.appendLine("----------------------")
        val totalTripSpend = expenses.sumOf { it.computedBillTotal() }
        sb.appendLine("Total expenses logged: ${expenses.size} (${formatRupees(totalTripSpend)})")

        val myPendingBills = expenses.filter {
            it.createdByUid != currentUserUid && isPendingGlowForUser(it, members, currentUserUid)
        }
        val myUploadedOpen = expenses.filter {
            it.createdByUid == currentUserUid && isPendingGlowForUser(it, members, currentUserUid)
        }

        if (myPendingBills.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("*My pending updates:*")
            myPendingBills.forEach { exp ->
                val uploader = memberMap[exp.createdByUid] ?: "Friend"
                if (needsFoodPickFromUser(exp, currentUserUid)) {
                    sb.appendLine("• [${exp.category.label}] ${exp.title} (by $uploader) — tap app to pick items")
                } else {
                    val myShare = amountUserOwes(exp, members, currentUserUid)
                    sb.appendLine("• [${exp.category.label}] ${exp.title} (by $uploader) — ${formatRupees(myShare)} pending")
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
