package com.hissab.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ExpenseCategory(val label: String) {
    FOOD("Food"),
    FUEL("Fuel"),
    STAY("Stay"),
    ACTIVITY("Activity"),
    OTHER("Other")
}

enum class BillSyncStatus(val label: String) {
    PENDING_WIFI_PARSE("Queued for Wi-Fi scan"),
    PARSED("Parsed"),
    MANUAL("Manual"),
    SYNCED("Synced")
}

data class Member(
    val uid: String,
    val name: String
)

data class ExpenseItem(
    val name: String,
    val price: Double,
    val assignedMemberUids: List<String>
)

@Entity(tableName = "expenses")
data class Expense(
    @PrimaryKey val id: String,
    val tripCode: String,
    val title: String,
    val category: ExpenseCategory,
    val paidByUid: String,
    val createdByUid: String,
    val totalAmount: Double,
    val gstAmount: Double = 0.0,
    val serviceCharge: Double = 0.0,
    val discountAmount: Double = 0.0,
    val editCount: Int = 0,
    val status: BillSyncStatus = BillSyncStatus.MANUAL,
    val localPhotoPath: String? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun canUserEdit(currentUserUid: String): Boolean {
        return currentUserUid == createdByUid && editCount < 2
    }

    fun editsRemaining(): Int = (2 - editCount).coerceAtLeast(0)
}

data class SettlementTransfer(
    val fromUid: String,
    val fromName: String,
    val toUid: String,
    val toName: String,
    val amount: Double,
    val isSettled: Boolean = false
)
