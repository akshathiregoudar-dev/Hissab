package com.hissab.app.data

import java.util.UUID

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
    if (name.isBlank() || name == "You") "Friend ${uid.takeLast(4).uppercase()}" else name

/** A "/" would make Firestore throw and crash the app. */
fun cleanTripCode(raw: String): String = raw.replace("/", "").trim().uppercase()
    .let { if (it == "." || it == "..") "" else it }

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
    fun canUserEdit(currentUserUid: String): Boolean {
        return currentUserUid == createdByUid && editCount < 2
    }

    fun editsRemaining(): Int = (2 - editCount).coerceAtLeast(0)

    fun foodItemsSubtotal(): Double = items.sumOf { it.price }

    fun computedBillTotal(): Double {
        return if (category == ExpenseCategory.FOOD && items.isNotEmpty()) {
            (foodItemsSubtotal() + gstAmount + serviceCharge - discountAmount).coerceAtLeast(0.0)
        } else {
            totalAmount.coerceAtLeast(0.0)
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
    val backfilledKeys: Set<String> = emptySet()
)

data class FoodBreakdown(
    val memberShares: Map<String, Double>,
    val unclaimedItems: List<FoodItem>,
    val unclaimedAmount: Double,
    val pendingMemberUids: List<String>,
    val zeroClaimMemberUids: List<String>,
    val smartAlertMessage: String?
)
