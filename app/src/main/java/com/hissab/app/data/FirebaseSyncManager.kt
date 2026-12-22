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

    /** Called when the cloud rejects a write, so failures are never silent. */
    var onWriteError: ((String) -> Unit)? = null

    // Bumped on every detach so a slow sign-in from an old trip can't attach its listeners.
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

        membersReg = tripRef.collection("members")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    onStatus(SyncStatus.OFFLINE, "Members sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    val uid = doc.getString("uid") ?: doc.id
                    val name = doc.getString("name") ?: return@mapNotNull null
                    Member(uid = uid, name = name)
                }.orEmpty()
                val fromServer = snap != null && !snap.metadata.isFromCache
                if (fromServer) {
                    onStatus(SyncStatus.ONLINE, null)
                } else {
                    onStatus(SyncStatus.OFFLINE, "Not connected yet. Changes will sync when you're online.")
                }
                onMembersChanged(list, fromServer)
            }

        expensesReg = tripRef.collection("expenses")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    onStatus(SyncStatus.OFFLINE, "Expenses sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { it.toExpenseOrNull() }.orEmpty()
                    .sortedByDescending { it.timestamp }
                onExpensesChanged(list, snap != null && !snap.metadata.isFromCache)
            }

        // Two simple equality listeners = strictly private 2-person visibility & zero composite index needed
        lenderLoansCache.clear()
        borrowerLoansCache.clear()

        var lenderFromServer = false

        fun emitMergedLoans() {
            val merged = (lenderLoansCache + borrowerLoansCache).values
                .filter { it.lenderUid == myUid || it.borrowerUid == myUid }
                .sortedByDescending { it.timestamp }
            onPrivateLoansChanged(merged, lenderFromServer)
        }

        loansLenderReg = tripRef.collection("microLoans")
            .whereEqualTo("lenderUid", myUid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null) {
                    onStatus(SyncStatus.OFFLINE, "Loan sync paused: ${err.localizedMessage ?: "check Firestore rules"}")
                    return@addSnapshotListener
                }
                lenderFromServer = snap != null && !snap.metadata.isFromCache
                lenderLoansCache.clear()
                snap?.documents?.mapNotNull { it.toMicroLoanOrNull() }?.forEach { loan ->
                    lenderLoansCache[loan.id] = loan
                }
                emitMergedLoans()
            }

        loansBorrowerReg = tripRef.collection("microLoans")
            .whereEqualTo("borrowerUid", myUid)
            .addSnapshotListener { snap, err ->
                if (err != null) return@addSnapshotListener
                borrowerLoansCache.clear()
                snap?.documents?.mapNotNull { it.toMicroLoanOrNull() }?.forEach { loan ->
                    borrowerLoansCache[loan.id] = loan
                }
                emitMergedLoans()
            }
    }

    private fun expenseRef(tripCode: String, expenseId: String) =
        db?.collection("trips")?.document(tripCode)?.collection("expenses")?.document(expenseId)

    private fun Task<Void>.reportFailure(what: String) {
        addOnFailureListener { err ->
            onWriteError?.invoke("Couldn't sync $what: ${err.localizedMessage ?: "unknown error"}")
        }
    }

    fun upsertMember(tripCode: String, member: Member) {
        val fbDb = db ?: return
        val data = hashMapOf(
            "uid" to member.uid,
            "name" to publicName(member.name, member.uid)
        )
        fbDb.collection("trips").document(tripCode)
            .collection("members").document(member.uid)
            .set(data, SetOptions.merge())
            .reportFailure("member")
    }

    /** Full-document write. Only for creating/uploading; later changes use the targeted updates below. */
    fun upsertExpense(tripCode: String, expense: Expense) {
        expenseRef(tripCode, expense.id)
            ?.set(expense.toMap(), SetOptions.merge())
            ?.reportFailure("expense")
    }

    // Targeted updates never overwrite friends' food picks with this phone's older copy.
    fun updateExpenseTitle(tripCode: String, expenseId: String, title: String, editCount: Int) {
        expenseRef(tripCode, expenseId)
            ?.update(mapOf<String, Any>("title" to title, "editCount" to editCount))
            ?.reportFailure("edit")
    }

    fun markSettled(tripCode: String, expenseId: String, memberUid: String) {
        expenseRef(tripCode, expenseId)
            ?.update("settledMemberUids", FieldValue.arrayUnion(memberUid))
            ?.reportFailure("settlement")
    }

    fun excludeMember(tripCode: String, expenseId: String, memberUid: String) {
        expenseRef(tripCode, expenseId)
            ?.update(
                mapOf<String, Any>(
                    "excludedMemberUids" to FieldValue.arrayUnion(memberUid),
                    "settledMemberUids" to FieldValue.arrayRemove(memberUid)
                )
            )
            ?.reportFailure("member removal")
    }

    /**
     * Transaction-safe Food selection freeze so concurrent friends tapping OK
     * never overwrite each other's item choices.
     */
    fun freezeFoodSelectionTransaction(
        tripCode: String,
        expenseId: String,
        userUid: String,
        selectedItemIds: Set<String>,
        onFailure: () -> Unit
    ) {
        val fbDb = db ?: return
        // Never signed in yet: keep the pick locally, it uploads with the bill later.
        if (auth?.currentUser == null) return
        val docRef = fbDb.collection("trips").document(tripCode)
            .collection("expenses").document(expenseId)

        fbDb.runTransaction { tx ->
            val snap = tx.get(docRef)
            check(snap.exists()) { "Bill is not uploaded yet" }
            val current = snap.toExpenseOrNull() ?: return@runTransaction null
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

            val updatePayload = hashMapOf<String, Any>(
                "items" to updatedItems.map { itemToMap(it) },
                "frozenMemberUids" to updatedFrozen
            )
            tx.update(docRef, updatePayload)
            null
        }.addOnFailureListener { onFailure() }
    }

    fun upsertMicroLoan(tripCode: String, loan: MicroLoan) {
        val fbDb = db ?: return
        val data = hashMapOf<String, Any?>(
            "id" to loan.id,
            "tripCode" to loan.tripCode,
            "lenderUid" to loan.lenderUid,
            "lenderName" to loan.lenderName,
            "borrowerUid" to loan.borrowerUid,
            "borrowerName" to loan.borrowerName,
            "reason" to loan.reason,
            "amount" to loan.amount,
            "isSettled" to loan.isSettled,
            "timestamp" to loan.timestamp,
            "settledAt" to loan.settledAt
        )
        fbDb.collection("trips").document(tripCode)
            .collection("microLoans").document(loan.id)
            .set(data, SetOptions.merge())
            .reportFailure("loan")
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
        "price" to item.price,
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
        "totalAmount" to totalAmount,
        "amountLocked" to amountLocked,
        "gstAmount" to gstAmount,
        "serviceCharge" to serviceCharge,
        "discountAmount" to discountAmount,
        "items" to items.map { itemToMap(it) },
        "excludedMemberUids" to excludedMemberUids,
        "frozenMemberUids" to frozenMemberUids,
        "settledMemberUids" to settledMemberUids,
        "editCount" to editCount,
        "aiScanned" to aiScanned,
        "timestamp" to timestamp
    )

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.toExpenseOrNull(): Expense? {
        return try {
            val rawItems = get("items") as? List<Map<String, Any>> ?: emptyList()
            val items = rawItems.mapNotNull { m ->
                val name = m["name"] as? String ?: return@mapNotNull null
                val price = (m["price"] as? Number)?.toDouble() ?: return@mapNotNull null
                val claimants = (m["claimedByUids"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                FoodItem(
                    id = (m["id"] as? String) ?: name,
                    name = name,
                    price = price,
                    isLocked = (m["isLocked"] as? Boolean) ?: true,
                    claimedByUids = claimants
                )
            }

            Expense(
                id = getString("id") ?: id,
                tripCode = getString("tripCode") ?: "",
                title = getString("title") ?: "Expense",
                category = ExpenseCategory.fromNameSafe(getString("category")),
                paidByUid = getString("paidByUid") ?: "",
                createdByUid = getString("createdByUid") ?: "",
                totalAmount = getDouble("totalAmount") ?: 0.0,
                amountLocked = getBoolean("amountLocked") ?: true,
                gstAmount = getDouble("gstAmount") ?: 0.0,
                serviceCharge = getDouble("serviceCharge") ?: 0.0,
                discountAmount = getDouble("discountAmount") ?: 0.0,
                items = items,
                excludedMemberUids = (get("excludedMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                frozenMemberUids = (get("frozenMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                settledMemberUids = (get("settledMemberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                editCount = (getLong("editCount") ?: 0L).toInt(),
                aiScanned = getBoolean("aiScanned") ?: false,
                timestamp = getLong("timestamp") ?: System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun DocumentSnapshot.toMicroLoanOrNull(): MicroLoan? {
        return try {
            MicroLoan(
                id = getString("id") ?: id,
                tripCode = getString("tripCode") ?: "",
                lenderUid = getString("lenderUid") ?: return null,
                lenderName = getString("lenderName") ?: "Friend",
                borrowerUid = getString("borrowerUid") ?: return null,
                borrowerName = getString("borrowerName") ?: "Friend",
                reason = getString("reason") ?: "Loan",
                amount = getDouble("amount") ?: 0.0,
                isSettled = getBoolean("isSettled") ?: false,
                timestamp = getLong("timestamp") ?: System.currentTimeMillis(),
                settledAt = getLong("settledAt")
            )
        } catch (_: Exception) {
            null
        }
    }
}
