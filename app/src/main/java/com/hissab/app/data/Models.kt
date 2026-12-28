package com.hissab.app.data

import java.util.Locale
import java.util.UUID

const val MAX_EXPENSE_EDITS = 2
const val MAX_MONEY_RUPEES = 10_000_000.0
const val MIN_MONEY_RUPEES = 0.01

private val STRICT_TRIP_CODE_REGEX = Regex("^[A-Za-z0-9]{3,16}$")

enum class ExpenseCategory(val label: String) {
    FOOD("Food"),
    FUEL("Fuel"),
    STAY("Stay");

    companion object {
        fun fromNameSafe(name: String?): ExpenseCategory =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FOOD
    }
}

data class Member(
    val uid: String,
    val name: String
)

/** "You" only makes sense on your own phone; friends need something that identifies you. */
fun publicName(name: String, uid: String): String =
    if (name.isBlank() || name == "You") "Friend ${uid.takeLast(4).uppercase(Locale.US)}" else name.trim().take(40)

/** Strict allowlist matching firestore.rules so slashes, homoglyphs, or oversized codes never pass. */
fun cleanTripCode(raw: String): String {
    val trimmed = raw.trim()
    return if (STRICT_TRIP_CODE_REGEX.matches(trimmed)) trimmed.uppercase(Locale.US) else ""
}

fun sanitizeMoney(value: Double): Double =
    if (value.isFinite() && value >= 0.0) value.coerceAtMost(MAX_MONEY_RUPEES) else 0.0

data class FoodItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val price: Double,
    val isLocked: Boolean = true,
    val claimedByUids: List<String> = emptyList()
)

data class Expense(
    val id: String = UUID.randomUUID().toString(),
    val tripCode: String,
    val title: String,
    val category: ExpenseCategory,
    val paidByUid: String,
    val createdByUid: String,
    val totalAmount: Double,
    val amountLocked: Boolean = true,
    val gstAmount: Double = 0.0,
    val serviceCharge: Double = 0.0,
    val discountAmount: Double = 0.0,
    val items: List<FoodItem> = emptyList(),
    val excludedMemberUids: List<String> = emptyList(),
    val frozenMemberUids: List<String> = emptyList(),
    val settledMemberUids: List<String> = emptyList(),
    val editCount: Int = 0,
    val aiScanned: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
) {
    /** Effective payer UID (falls back to createdByUid if legacy record omitted paidByUid). */
    val effectivePayerUid: String
        get() = paidByUid.ifBlank { createdByUid }

    fun canUserEdit(currentUserUid: String): Boolean {
        return currentUserUid == createdByUid && editCount in 0 until MAX_EXPENSE_EDITS
    }

    fun editsRemaining(): Int = (MAX_EXPENSE_EDITS - editCount).coerceIn(0, MAX_EXPENSE_EDITS)

    fun foodItemsSubtotal(): Double = items.sumOf { sanitizeMoney(it.price) }

    fun computedBillTotal(): Double {
        return if (category == ExpenseCategory.FOOD && items.isNotEmpty()) {
            val gross = foodItemsSubtotal() + sanitizeMoney(gstAmount) + sanitizeMoney(serviceCharge)
            val safeDiscount = sanitizeMoney(discountAmount).coerceAtMost(gross)
            (gross - safeDiscount).coerceAtLeast(0.0)
        } else {
            sanitizeMoney(totalAmount)
        }
    }
}

data class MicroLoan(
    val id: String = UUID.randomUUID().toString(),
    val tripCode: String,
    val lenderUid: String,
    val lenderName: String,
    val borrowerUid: String,
    val borrowerName: String,
    val reason: String,
    val amount: Double,
    val isSettled: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
    val settledAt: Long? = null
)

data class LocalAppState(
    val myUid: String = "",
    val myName: String = "You",
    val tripCode: String = "TRIP26",
    val tripName: String = "Friends Trip",
    val isDarkTheme: Boolean = true,
    val members: List<Member> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val microLoans: List<MicroLoan> = emptyList(),
    val notifiedExpenseIds: Set<String> = emptySet(),
    val backfilledKeys: Set<String> = emptySet(),
    val notifPermissionAsked: Boolean = false
)

data class FoodBreakdown(
    val memberShares: Map<String, Double>,
    val unclaimedItems: List<FoodItem>,
    val unclaimedAmount: Double,
    val pendingMemberUids: List<String>,
    val zeroClaimMemberUids: List<String>,
    val smartAlertMessage: String?
)
