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
    fun parseAmounts_rejectBadScientificSubPaisaAndOverflow() {
        for (bad in listOf("", " ", "abc", "0", "-5", "0.001", "NaN", "Infinity", "1e5", "100d", "100f", "10000000.01")) {
            assertNull("Expected null for '$bad'", SplitCalculator.parsePositiveAmount(bad))
        }
        assertEquals(0.01, SplitCalculator.parsePositiveAmount("0.01")!!, 0.0)
        assertEquals(45.5, SplitCalculator.parsePositiveAmount("45.50")!!, 0.0)
        assertEquals(0.0, SplitCalculator.parseNonNegativeAmount("")!!, 0.0)
        assertNull(SplitCalculator.parseNonNegativeAmount("NaN"))
        assertNull(SplitCalculator.parseNonNegativeAmount("-1"))
    }

    @Test
    fun cleanTripCode_enforcesStrictAllowlist() {
        assertEquals("GOA26", cleanTripCode("goa26"))
        assertEquals("", cleanTripCode("ab"))
        assertEquals("", cleanTripCode("REAL/EVIL"))
        assertEquals("", cleanTripCode("GOA 26\n"))
        assertEquals("", cleanTripCode("A".repeat(17)))
    }

    @Test
    fun formatRupees_preservesExactPaise() {
        assertEquals("₹10", SplitCalculator.formatRupees(10.0))
        assertEquals("₹10.01", SplitCalculator.formatRupees(10.01))
        assertEquals("₹10.99", SplitCalculator.formatRupees(10.99))
        assertEquals("₹1000.01", SplitCalculator.formatRupees(1000.01))
        assertEquals("₹0", SplitCalculator.formatRupees(Double.NaN))
    }

    @Test
    fun equalSplit_distributesRemainderAndDedupMembers() {
        val dupMembers = listOf(Member("u1", "A"), Member("u1", "A"), Member("u2", "B"), Member("u3", "C"))
        val exp = Expense("e1", "T1", "Fuel", ExpenseCategory.FUEL, "u1", "u1", 100.0)
        val shares = SplitCalculator.calculateEqualShares(exp, dupMembers)
        assertEquals(3, shares.size)
        val totalPaise = shares.values.sumOf { SplitCalculator.toPaise(it) }
        assertEquals(10000L, totalPaise)
    }

    @Test
    fun foodSplit_handlesInfinityNegativeDiscountAndReconcilesTotal() {
        val exp = Expense(
            id = "f1",
            tripCode = "T1",
            title = "Dinner",
            category = ExpenseCategory.FOOD,
            paidByUid = "u1",
            createdByUid = "u1",
            totalAmount = 100.0,
            gstAmount = Double.POSITIVE_INFINITY,
            serviceCharge = Double.POSITIVE_INFINITY,
            discountAmount = -500.0,
            items = listOf(
                FoodItem("i1", "Pizza", 100.0, claimedByUids = listOf("u1", "u2", "u3"))
            ),
            frozenMemberUids = listOf("u1", "u2", "u3")
        )
        val breakdown = SplitCalculator.calculateFoodBreakdown(exp, members)
        assertTrue(breakdown.memberShares.values.all { it.isFinite() })

        val cleanExp = Expense(
            id = "f2",
            tripCode = "T1",
            title = "Lunch",
            category = ExpenseCategory.FOOD,
            paidByUid = "u1",
            createdByUid = "u1",
            totalAmount = 118.0,
            gstAmount = 18.0,
            items = listOf(
                FoodItem("i1", "Paneer", 100.0, claimedByUids = listOf("u1", "u2", "u3"))
            ),
            frozenMemberUids = listOf("u1", "u2", "u3")
        )
        val cleanBreakdown = SplitCalculator.calculateFoodBreakdown(cleanExp, members)
        val sumPaise = cleanBreakdown.memberShares.values.sumOf { SplitCalculator.toPaise(it) } +
            SplitCalculator.toPaise(cleanBreakdown.unclaimedAmount)
        assertEquals(11800L, sumPaise)
        assertEquals(0.0, cleanBreakdown.unclaimedAmount, 0.0)
    }

    @Test
    fun pendingGlow_detectsHalfRupeeAndRejectsNonMembers() {
        val exp = Expense("e2", "T1", "Chai", ExpenseCategory.FUEL, "u1", "u1", 1.50)
        assertTrue(SplitCalculator.isPendingGlowForUser(exp, members, "u2"))
        assertFalse(SplitCalculator.isPendingGlowForUser(exp, members, "stranger"))
    }

    @Test
    fun expense_blocksNegativeEditCount() {
        val tampered = Expense("e3", "T1", "Bill", ExpenseCategory.STAY, "u1", "u1", 100.0, editCount = -3)
        assertFalse(tampered.canUserEdit("u1"))
        assertEquals(2, tampered.editsRemaining())
    }
}
