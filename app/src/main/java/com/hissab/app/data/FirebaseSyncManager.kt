package com.hissab.app.data

import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions

enum class SyncStatus(val label: String) {
    CONNECTING("Connecting…"),
    ONLINE("Online • Synced"),
    OFFLINE("Offline Mode (Local)")
}

class FirebaseSyncManager {

    private var auth: FirebaseAuth? = null
    private var db: FirebaseFirestore? = null

    private var membersReg: ListenerRegistration? = null
    private var expensesReg: ListenerRegistration? = null
    private var loansLenderReg: ListenerRegistration? = null
    private var loansBorrowerReg: ListenerRegistration? = null

    private val lenderLoansCache = mutableMapOf<String, MicroLoan>()
    private val borrowerLoansCache = mutableMapOf<String, MicroLoan>()

    var activeUid: String? = null
        private set

    var onWriteError: ((String) -> Unit)? = null

    private var generation = 0

    fun initAndConnect(
        tripCode: String,
        myName: String,
        onStatus: (SyncStatus, String?) -> Unit,
        onAuthenticated: (String) -> Unit,
        onMembersChanged: (List<Member>, fromServer: Boolean) -> Unit,
        onExpensesChanged: (List<Expense>, fromServer: Boolean) -> Unit,
        onPrivateLoansChanged: (List<MicroLoan>, fromServer: Boolean) -> Unit
    ) {
        onStatus(SyncStatus.CONNECTING, null)
        val myGeneration = generation
        try {
            val fbAuth = FirebaseAuth.getInstance()
            val fbDb = FirebaseFirestore.getInstance()
            auth = fbAuth
            db = fbDb

            val current = fbAuth.currentUser
            if (current != null) {
                activeUid = current.uid
                onAuthenticated(current.uid)
                upsertMember(tripCode, Member(current.uid, myName))
                attachListeners(
                    tripCode = tripCode,
                    myUid = current.uid,
                    onStatus = onStatus,
                    onMembersChanged = onMembersChanged,
                    onExpensesChanged = onExpensesChanged,
                    onPrivateLoansChanged = onPrivateLoansChanged
                )
            } else {
                fbAuth.signInAnonymously()
                    .addOnSuccessListener { result ->
                        if (myGeneration != generation) return@addOnSuccessListener
                        val uid = result.user?.uid
                        if (uid != null) {
                            activeUid = uid
                            onAuthenticated(uid)
                            upsertMember(tripCode, Member(uid, myName))
                            attachListeners(
                                tripCode = tripCode,
                                myUid = uid,
                                onStatus = onStatus,
                                onMembersChanged = onMembersChanged,
                                onExpensesChanged = onExpensesChanged,
                                onPrivateLoansChanged = onPrivateLoansChanged
                            )
                        } else {
                            onStatus(SyncStatus.OFFLINE, "Could not sign in anonymously. Using local storage.")
                        }
                    }
                    .addOnFailureListener { err ->
                        // Guard against stale failure from a previous trip overwriting the new connection status.
                        if (myGeneration != generation) return@addOnFailureListener
                        onStatus(
                            SyncStatus.OFFLINE,
                            "Enable Anonymous Auth in Firebase Console for live group sync (${err.localizedMessage ?: "offline"})."
                        )
                    }
            }
        } catch (e: Exception) {
            onStatus(SyncStatus.OFFLINE, "Using offline local mode (${e.localizedMessage ?: "no cloud"}).")
        }
    }

    private fun attachListeners(
        tripCode: String,
        myUid: String,
        onStatus: (SyncStatus, String?) -> Unit,
        onMembersChanged: (List<Member>, Boolean) -> Unit,
        onExpensesChanged: (List<Expense>, Boolean) -> Unit,
        onPrivateLoansChanged: (List<MicroLoan>, Boolean) -> Unit
    ) {
        removeListeners()
        val fbDb = db ?: return
        val tripRef = fbDb.collection("trips").document(tripCode)

        var membersOnline = false
        var expensesOnline = false
        var lenderOnline = false
        var borrowerOnline = false

        fun updateCombinedStatus(errHint: String? = null) {
            if (errHint != null) {
                onStatus(SyncStatus.OFFLINE, errHint)
            } else if (membersOnline && expensesOnline) {
                onStatus(SyncStatus.ONLINE, null)
            } else {
                onStatus(SyncStatus.OFFLINE, "Not connected yet. Changes will sync when you're online.")
            }
        }

        membersReg = tripRef.collection("members")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    membersOnline = false
                    updateCombinedStatus("Members sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    val name = doc.getString("name") ?: return@mapNotNull null
                    Member(uid = doc.id, name = name)
                }.orEmpty().distinctBy { it.uid }
                membersOnline = snap != null && !snap.metadata.isFromCache
                updateCombinedStatus()
                onMembersChanged(list, membersOnline)
            }

        expensesReg = tripRef.collection("expenses")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    expensesOnline = false
                    updateCombinedStatus("Expenses sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                expensesOnline = snap != null && !snap.metadata.isFromCache
                val list = snap?.documents?.mapNotNull { it.toExpenseOrNull(tripCode) }.orEmpty()
                    .sortedByDescending { it.timestamp }
                updateCombinedStatus()
                onExpensesChanged(list, expensesOnline)
            }

        lenderLoansCache.clear()
        borrowerLoansCache.clear()

        fun emitMergedLoans() {
            val merged = (lenderLoansCache + borrowerLoansCache).values
                .filter { it.lenderUid == myUid || it.borrowerUid == myUid }
                .sortedByDescending { it.timestamp }
            onPrivateLoansChanged(merged, lenderOnline && borrowerOnline)
        }

        loansLenderReg = tripRef.collection("microLoans")
            .whereEqualTo("lenderUid", myUid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    lenderOnline = false
                    updateCombinedStatus("Loan sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                lenderOnline = snap != null && !snap.metadata.isFromCache
                lenderLoansCache.clear()
                snap?.documents?.mapNotNull { it.toMicroLoanOrNull(tripCode) }?.forEach { loan ->
                    lenderLoansCache[loan.id] = loan
                }
                emitMergedLoans()
            }

        loansBorrowerReg = tripRef.collection("microLoans")
            .whereEqualTo("borrowerUid", myUid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    borrowerOnline = false
                    updateCombinedStatus("Incoming loan sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                borrowerOnline = snap != null && !snap.metadata.isFromCache
                borrowerLoansCache.clear()
                snap?.documents?.mapNotNull { it.toMicroLoanOrNull(tripCode) }?.forEach { loan ->
                    borrowerLoansCache[loan.id] = loan
                }
                emitMergedLoans()
            }
    }

    private fun expenseRef(tripCode: String, expenseId: String) =
        db?.collection("trips")?.document(tripCode)?.collection("expenses")?.document(expenseId)

    private fun Task<Void>.reportFailure(what: String, onError: (() -> Unit)? = null) {
        addOnFailureListener { err ->
            onError?.invoke()
            onWriteError?.invoke("Couldn't sync $what: ${err.localizedMessage ?: "unknown error"}")
        }
    }

    fun upsertMember(tripCode: String, member: Member, onSuccess: (() -> Unit)? = null, onFailure: (() -> Unit)? = null) {
        val fbDb = db ?: return
        val data = hashMapOf(
            "uid" to member.uid,
            "name" to publicName(member.name, member.uid)
        )
        fbDb.collection("trips").document(tripCode)
            .collection("members").document(member.uid)
            .set(data, SetOptions.merge())
            .addOnSuccessListener { onSuccess?.invoke() }
            .reportFailure("member", onFailure)
    }

    fun upsertExpense(tripCode: String, expense: Expense, onFailure: (() -> Unit)? = null) {
        expenseRef(tripCode, expense.id)
            ?.set(expense.toMap(), SetOptions.merge())
            ?.reportFailure("expense", onFailure)
    }

    fun updateExpenseTitle(
        tripCode: String,
        expenseId: String,
        title: String,
        editCount: Int,
        onFailure: (() -> Unit)? = null
    ) {
        expenseRef(tripCode, expenseId)
            ?.update(mapOf<String, Any>("title" to title, "editCount" to editCount))
            ?.reportFailure("edit", onFailure)
    }

    fun markSettled(
        tripCode: String,
        expenseId: String,
        memberUid: String,
        onFailure: (() -> Unit)? = null
    ) {
        expenseRef(tripCode, expenseId)
            ?.update("settledMemberUids", FieldValue.arrayUnion(memberUid))
            ?.reportFailure("settlement", onFailure)
    }

    fun excludeMember(
        tripCode: String,
        expenseId: String,
        memberUid: String,
        updatedItems: List<FoodItem>,
        onFailure: (() -> Unit)? = null
    ) {
        expenseRef(tripCode, expenseId)
            ?.update(
                mapOf<String, Any>(
                    "excludedMemberUids" to FieldValue.arrayUnion(memberUid),
                    "settledMemberUids" to FieldValue.arrayRemove(memberUid),
                    "items" to updatedItems.map { itemToMap(it) }
                )
            )
            ?.reportFailure("member removal", onFailure)
    }

    fun freezeFoodSelectionTransaction(
        tripCode: String,
        expenseId: String,
        userUid: String,
        selectedItemIds: Set<String>,
        onSuccess: () -> Unit,
        onFailure: () -> Unit
    ) {
        val fbDb = db
        if (fbDb == null || auth?.currentUser == null) {
            onFailure()
            return
        }
        val docRef = fbDb.collection("trips").document(tripCode)
            .collection("expenses").document(expenseId)

        fbDb.runTransaction { tx ->
            val snap = tx.get(docRef)
            check(snap.exists()) { "Bill is not uploaded yet" }
            val current = snap.toExpenseOrNull(tripCode) ?: return@runTransaction null
            if (userUid in current.frozenMemberUids || userUid in current.excludedMemberUids) {
                return@runTransaction null
            }

            val updatedItems = current.items.map { item ->
                val newClaimants = if (item.id in selectedItemIds) {
                    (item.claimedByUids + userUid).distinct()
                } else {
                    item.claimedByUids.filter { it != userUid }
                }
                item.copy(claimedByUids = newClaimants)
            }
            val updatedFrozen = (current.frozenMemberUids + userUid).distinct()

            tx.update(
                docRef,
                hashMapOf<String, Any>(
                    "items" to updatedItems.map { itemToMap(it) },
                    "frozenMemberUids" to updatedFrozen
                )
            )
            null
        }
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure() }
    }

    fun upsertMicroLoan(tripCode: String, loan: MicroLoan, onFailure: (() -> Unit)? = null) {
        val fbDb = db ?: return
        val data = hashMapOf<String, Any?>(
            "id" to loan.id,
            "tripCode" to loan.tripCode,
            "lenderUid" to loan.lenderUid,
            "lenderName" to loan.lenderName,
            "borrowerUid" to loan.borrowerUid,
            "borrowerName" to loan.borrowerName,
            "reason" to loan.reason,
            "amount" to sanitizeMoney(loan.amount),
            "isSettled" to loan.isSettled,
            "timestamp" to loan.timestamp,
            "settledAt" to loan.settledAt
        )
        fbDb.collection("trips").document(tripCode)
            .collection("microLoans").document(loan.id)
            .set(data, SetOptions.merge())
            .reportFailure("loan", onFailure)
    }

    fun markLoanSettled(
        tripCode: String,
        loanId: String,
        settledAt: Long,
        onFailure: (() -> Unit)? = null
    ) {
        db?.collection("trips")?.document(tripCode)
            ?.collection("microLoans")?.document(loanId)
            ?.update(mapOf<String, Any>("isSettled" to true, "settledAt" to settledAt))
            ?.reportFailure("loan settlement", onFailure)
    }

    fun detachListeners() {
        generation++
        removeListeners()
    }

    private fun removeListeners() {
        membersReg?.remove()
        expensesReg?.remove()
        loansLenderReg?.remove()
        loansBorrowerReg?.remove()
        membersReg = null
        expensesReg = null
        loansLenderReg = null
        loansBorrowerReg = null
    }

    private fun itemToMap(item: FoodItem): Map<String, Any> = hashMapOf(
        "id" to item.id,
        "name" to item.name,
        "price" to sanitizeMoney(item.price),
        "isLocked" to item.isLocked,
        "claimedByUids" to item.claimedByUids
    )

    private fun Expense.toMap(): Map<String, Any> = hashMapOf(
        "id" to id,
        "tripCode" to tripCode,
        "title" to title,
        "category" to category.name,
        "paidByUid" to paidByUid,
        "createdByUid" to createdByUid,
        "totalAmount" to sanitizeMoney(totalAmount),
        "amountLocked" to amountLocked,
        "gstAmount" to sanitizeMoney(gstAmount),
        "serviceCharge" to sanitizeMoney(serviceCharge),
        "discountAmount" to sanitizeMoney(discountAmount),
        "items" to items.map { itemToMap(it) },
        "excludedMemberUids" to excludedMemberUids,
        "frozenMemberUids" to frozenMemberUids,
        "settledMemberUids" to settledMemberUids,
        "editCount" to editCount.coerceIn(0, MAX_EXPENSE_EDITS),
        "aiScanned" to aiScanned,
        "timestamp" to timestamp
    )

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.toExpenseOrNull(defaultTripCode: String): Expense? {
        return try {
            val rawItems = get("items") as? List<Map<String, Any>> ?: emptyList()
            val items = rawItems.mapIndexedNotNull { idx, m ->
                val name = (m["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
                val price = sanitizeMoney((m["price"] as? Number)?.toDouble() ?: return@mapIndexedNotNull null)
                val claimants = (m["claimedByUids"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                FoodItem(
                    id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: "${id}_item_$idx",
                    name = name,
                    price = price,
                    isLocked = (m["isLocked"] as? Boolean) ?: true,
                    claimedByUids = claimants
                )
            }

            Expense(
                id = id,
                tripCode = getString("tripCode")?.ifBlank { defaultTripCode } ?: defaultTripCode,
                title = getString("title") ?: "Expense",
                category = ExpenseCategory.fromNameSafe(getString("category")),
                paidByUid = getString("paidByUid") ?: "",
                createdByUid = getString("createdByUid") ?: "",
                totalAmount = sanitizeMoney(getDouble("totalAmount") ?: 0.0),
                amountLocked = getBoolean("amountLocked") ?: true,
                gstAmount = sanitizeMoney(getDouble("gstAmount") ?: 0.0),
                serviceCharge = sanitizeMoney(getDouble("serviceCharge") ?: 0.0),
                discountAmount = sanitizeMoney(getDouble("discountAmount") ?: 0.0),
                items = items,
                excludedMemberUids = (get("excludedMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                frozenMemberUids = (get("frozenMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                settledMemberUids = (get("settledMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                editCount = (getLong("editCount") ?: 0L).toInt().coerceIn(0, MAX_EXPENSE_EDITS),
                aiScanned = getBoolean("aiScanned") ?: false,
                timestamp = getLong("timestamp") ?: System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun DocumentSnapshot.toMicroLoanOrNull(defaultTripCode: String): MicroLoan? {
        return try {
            MicroLoan(
                id = id,
                tripCode = getString("tripCode")?.ifBlank { defaultTripCode } ?: defaultTripCode,
                lenderUid = getString("lenderUid") ?: return null,
                lenderName = getString("lenderName") ?: "Friend",
                borrowerUid = getString("borrowerUid") ?: return null,
                borrowerName = getString("borrowerName") ?: "Friend",
                reason = getString("reason") ?: "Loan",
                amount = sanitizeMoney(getDouble("amount") ?: 0.0),
                isSettled = getBoolean("isSettled") ?: false,
                timestamp = getLong("timestamp") ?: System.currentTimeMillis(),
                settledAt = getLong("settledAt")
            )
        } catch (_: Exception) {
            null
        }
    }
}
