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
    SYNCING("Scanning bill"),
    PARSED("Parsed"),
    FAILED("Scan failed"),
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
    val cgstAmount: Double = 0.0,
    val sgstAmount: Double = 0.0,
    val serviceCharge: Double = 0.0,
    val discountAmount: Double = 0.0,
    val editCount: Int = 0,
    val status: BillSyncStatus = BillSyncStatus.MANUAL,
    val localPhotoPath: String? = null,
    val itemsJson: String? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun canUserEdit(currentUserUid: String): Boolean {
        return currentUserUid == createdByUid && editCount in 0 until MAX_EDITS
    }

    fun editsRemaining(): Int = (MAX_EDITS - editCount).coerceIn(0, MAX_EDITS)

    companion object {
        const val MAX_EDITS = 2
    }
}

@Entity(tableName = "settlements")
data class SettlementRecord(
    @PrimaryKey val key: String,
    val tripCode: String,
    val fromUid: String,
    val toUid: String,
    val amountPaise: Long,
    val confirmedByUid: String,
    val settledAt: Long = System.currentTimeMillis()
)

data class SettlementTransfer(
    val fromUid: String,
    val fromName: String,
    val toUid: String,
    val toName: String,
    val amount: Double,
    val amountPaise: Long = Math.round(amount * 100.0),
    val isSettled: Boolean = false
)
