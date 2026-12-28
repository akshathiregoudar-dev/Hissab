package com.hissab.app

import com.hissab.app.data.*
import org.junit.Assert.*
import org.junit.Test

class SplitCalculatorTest {

    private val members = listOf(
        Member("u1", "You"),
        Member("u2", "Friend 1"),
        Member("u3", "Friend 2")
    )

    @Test
    fun parseValidAmount_rejectsBadAndExtremeInputs() {
        assertNull(SplitCalculator.parseValidAmount(""))
        assertNull(SplitCalculator.parseValidAmount("   "))
        assertNull(SplitCalculator.parseValidAmount("abc"))
        assertNull(SplitCalculator.parseValidAmount("0"))
        assertNull(SplitCalculator.parseValidAmount("-50"))
        assertNull(SplitCalculator.parseValidAmount("NaN"))
        assertNull(SplitCalculator.parseValidAmount("Infinity"))
        assertNull(SplitCalculator.parseValidAmount("1e309"))
        assertNull(SplitCalculator.parseValidAmount("10000000.01"))

        assertEquals(123.45, SplitCalculator.parseValidAmount("123.45")!!, 0.0)
        assertEquals(0.01, SplitCalculator.parseValidAmount("0.01")!!, 0.0)
    }

    @Test
    fun sanitizeTripCode_enforcesStrictAllowlist() {
        assertEquals("GOA26", SplitCalculator.sanitizeTripCode("goa26"))
        assertNull(SplitCalculator.sanitizeTripCode(""))
        assertNull(SplitCalculator.sanitizeTripCode("ab"))
        assertNull(SplitCalculator.sanitizeTripCode("GOA 26\nphish"))
        assertNull(SplitCalculator.sanitizeTripCode("a/b"))
        assertNull(SplitCalculator.sanitizeTripCode("A".repeat(17)))
    }

    @Test
    fun computeNetBalances_handlesSubHalfRupeeAndSumsToZero() {
        val exp = Expense(
            id = "e1", tripCode = "T1", title = "Gum", category = ExpenseCategory.FOOD,
            paidByUid = "u2", createdByUid = "u2", totalAmount = 1.50
        )
        val balances = SplitCalculator.computeNetBalancesPaise(members, listOf(exp))
        assertEquals(0L, balances.values.sum())
        assertEquals(-50L, balances["u1"])
        assertEquals(100L, balances["u2"])
        assertEquals(-50L, balances["u3"])

        val transfers = SplitCalculator.simplifyDebtsPaise(members.associate { it.uid to it.name }, balances)
        assertEquals(2, transfers.size)
        assertTrue(transfers.all { it.amountPaise == 50L })
    }

    @Test
    fun computeNetBalances_ignoresNaNInfinityNegativePendingAndUnknownPayer() {
        val badExpenses = listOf(
            Expense("1", "T1", "NaN", ExpenseCategory.FOOD, "u1", "u1", Double.NaN),
            Expense("2", "T1", "Inf", ExpenseCategory.FOOD, "u1", "u1", Double.POSITIVE_INFINITY),
            Expense("3", "T1", "Neg", ExpenseCategory.FOOD, "u1", "u1", -500.0),
            Expense("4", "T1", "Pending", ExpenseCategory.FOOD, "u1", "u1", 5000.0, status = BillSyncStatus.PENDING_WIFI_PARSE),
            Expense("5", "T1", "Ghost", ExpenseCategory.FOOD, "u99", "u99", 3000.0)
        )
        val balances = SplitCalculator.computeNetBalancesPaise(members, badExpenses)
        assertTrue(balances.values.all { it == 0L })
    }

    @Test
    fun computeNetBalances_deduplicatesDuplicateMembers() {
        val dupMembers = listOf(Member("u1", "You"), Member("u2", "Friend 1"), Member("u2", "Friend 1"))
        val exp = Expense("1", "T1", "Cab", ExpenseCategory.FUEL, "u1", "u1", 300.0)
        val balances = SplitCalculator.computeNetBalancesPaise(dupMembers, listOf(exp))
        assertEquals(15000L, balances["u1"])
        assertEquals(-15000L, balances["u2"])
    }

    @Test
    fun calculateItemWiseShares_reconcilesRoundingAndDedupsAndCapsDiscount() {
        val shares = SplitCalculator.calculateItemWiseShares(
            items = listOf(
                ExpenseItem("Pizza", 300.0, listOf("u1", "u2", "u2")),
                ExpenseItem("Water", 100.0, emptyList())
            ),
            gstAmount = 50.0,
            serviceCharge = 0.0,
            discountAmount = 0.0,
            allMemberUids = listOf("u1", "u2")
        )
        val totalPaise = shares.values.sumOf { SplitCalculator.toPaise(it) }
        assertEquals(45000L, totalPaise)

        val capped = SplitCalculator.calculateItemWiseShares(
            items = listOf(ExpenseItem("Tea", 100.0, listOf("u1", "u2"))),
            gstAmount = 0.0,
            serviceCharge = 0.0,
            discountAmount = 500.0
        )
        assertTrue(capped.values.all { it == 0.0 })
    }

    @Test
    fun settlementKey_avoidsDelimiterCollisionAndBindsAmount() {
        val k1 = SplitCalculator.settlementKey("u_1", "2", 10000L)
        val k2 = SplitCalculator.settlementKey("u", "1_2", 10000L)
        val k3 = SplitCalculator.settlementKey("u_1", "2", 20000L)
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
    }

    @Test
    fun expense_blocksNegativeEditCountBypass() {
        val tampered = Expense("1", "T1", "Bill", ExpenseCategory.OTHER, "u1", "u1", 100.0, editCount = -3)
        assertFalse(tampered.canUserEdit("u1"))
        assertEquals(2, tampered.editsRemaining())
    }

    @Test
    fun formatRupees_preservesPaiseOnlyWhenNeeded() {
        assertEquals("₹100", SplitCalculator.formatRupees(100.0))
        assertEquals("₹33.33", SplitCalculator.formatRupees(33.33))
        assertEquals("₹0.50", SplitCalculator.formatRupees(0.50))
    }

    @Test
    fun formatWhatsAppSummary_distinguishesEmptyFromSettled() {
        val noExp = SplitCalculator.formatWhatsAppSummary("Goa", emptyList(), hasExpenses = false)
        assertTrue(noExp.contains("No expenses logged yet."))
        val settled = SplitCalculator.formatWhatsAppSummary("Goa", emptyList(), hasExpenses = true)
        assertTrue(settled.contains("Everyone is settled up!"))
    }
}
