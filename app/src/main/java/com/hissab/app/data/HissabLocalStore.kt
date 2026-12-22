package com.hissab.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class HissabLocalStore(private val context: Context) {

    private val stateFile: File
        get() = File(context.filesDir, "hissab_state_v2.json")

    @Synchronized
    fun load(): LocalAppState {
        if (!stateFile.exists()) {
            return LocalAppState(myUid = UUID.randomUUID().toString())
        }
        return try {
            val json = JSONObject(stateFile.readText(Charsets.UTF_8))
            val members = json.optJSONArray("members").toListOfObjects { obj ->
                Member(
                    uid = obj.optString("uid"),
                    name = obj.optString("name", "Friend")
                )
            }.filter { it.uid.isNotBlank() }

            val expenses = json.optJSONArray("expenses").toListOfObjects { obj ->
                Expense(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    tripCode = obj.optString("tripCode", "TRIP26"),
                    title = obj.optString("title", "Expense"),
                    category = ExpenseCategory.fromNameSafe(obj.optString("category")),
                    paidByUid = obj.optString("paidByUid"),
                    createdByUid = obj.optString("createdByUid"),
                    totalAmount = obj.optDouble("totalAmount", 0.0),
                    amountLocked = obj.optBoolean("amountLocked", true),
                    gstAmount = obj.optDouble("gstAmount", 0.0),
                    serviceCharge = obj.optDouble("serviceCharge", 0.0),
                    discountAmount = obj.optDouble("discountAmount", 0.0),
                    items = obj.optJSONArray("items").toListOfObjects { itemObj ->
                        FoodItem(
                            id = itemObj.optString("id", UUID.randomUUID().toString()),
                            name = itemObj.optString("name", "Item"),
                            price = itemObj.optDouble("price", 0.0),
                            isLocked = itemObj.optBoolean("isLocked", true),
                            claimedByUids = itemObj.optJSONArray("claimedByUids").toStringList()
                        )
                    },
                    excludedMemberUids = obj.optJSONArray("excludedMemberUids").toStringList(),
                    frozenMemberUids = obj.optJSONArray("frozenMemberUids").toStringList(),
                    settledMemberUids = obj.optJSONArray("settledMemberUids").toStringList(),
                    editCount = obj.optInt("editCount", 0),
                    aiScanned = obj.optBoolean("aiScanned", false),
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
            }

            val loans = json.optJSONArray("microLoans").toListOfObjects { obj ->
                MicroLoan(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    tripCode = obj.optString("tripCode", "TRIP26"),
                    lenderUid = obj.optString("lenderUid"),
                    lenderName = obj.optString("lenderName", "Friend"),
                    borrowerUid = obj.optString("borrowerUid"),
                    borrowerName = obj.optString("borrowerName", "Friend"),
                    reason = obj.optString("reason", "Loan"),
                    amount = obj.optDouble("amount", 0.0),
                    isSettled = obj.optBoolean("isSettled", false),
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                    settledAt = if (obj.isNull("settledAt")) null else obj.optLong("settledAt")
                )
            }

            val notified = json.optJSONArray("notifiedExpenseIds").toStringList().toSet()

            val tripCode = cleanTripCode(json.optString("tripCode", "TRIP26")).ifBlank { "TRIP26" }

            LocalAppState(
                myUid = json.optString("myUid").ifBlank { UUID.randomUUID().toString() },
                myName = json.optString("myName", "You").ifBlank { "You" },
                tripCode = tripCode,
                tripName = json.optString("tripName", "Friends Trip").ifBlank { "Friends Trip" },
                isDarkTheme = json.optBoolean("isDarkTheme", true),
                members = members,
                // Drop leftovers from other trips (older versions mixed them on invite-link joins)
                expenses = expenses.filter { it.tripCode == tripCode },
                microLoans = loans.filter { it.tripCode == tripCode },
                notifiedExpenseIds = notified,
                backfilledKeys = json.optJSONArray("backfilledKeys").toStringList().toSet()
            )
        } catch (_: Exception) {
            // Keep the unreadable file for recovery instead of silently overwriting it
            stateFile.renameTo(File(context.filesDir, "hissab_state_v2.corrupt.json"))
            LocalAppState(myUid = UUID.randomUUID().toString())
        }
    }

    @Synchronized
    fun save(state: LocalAppState) {
        try {
            val root = JSONObject().apply {
                put("myUid", state.myUid)
                put("myName", state.myName)
                put("tripCode", state.tripCode)
                put("tripName", state.tripName)
                put("isDarkTheme", state.isDarkTheme)

                put("members", JSONArray().apply {
                    state.members.forEach { m ->
                        put(JSONObject().apply {
                            put("uid", m.uid)
                            put("name", m.name)
                        })
                    }
                })

                put("expenses", JSONArray().apply {
                    state.expenses.forEach { exp ->
                        put(JSONObject().apply {
                            put("id", exp.id)
                            put("tripCode", exp.tripCode)
                            put("title", exp.title)
                            put("category", exp.category.name)
                            put("paidByUid", exp.paidByUid)
                            put("createdByUid", exp.createdByUid)
                            put("totalAmount", exp.totalAmount)
                            put("amountLocked", exp.amountLocked)
                            put("gstAmount", exp.gstAmount)
                            put("serviceCharge", exp.serviceCharge)
                            put("discountAmount", exp.discountAmount)
                            put("items", JSONArray().apply {
                                exp.items.forEach { item ->
                                    put(JSONObject().apply {
                                        put("id", item.id)
                                        put("name", item.name)
                                        put("price", item.price)
                                        put("isLocked", item.isLocked)
                                        put("claimedByUids", JSONArray(item.claimedByUids))
                                    })
                                }
                            })
                            put("excludedMemberUids", JSONArray(exp.excludedMemberUids))
                            put("frozenMemberUids", JSONArray(exp.frozenMemberUids))
                            put("settledMemberUids", JSONArray(exp.settledMemberUids))
                            put("editCount", exp.editCount)
                            put("aiScanned", exp.aiScanned)
                            put("timestamp", exp.timestamp)
                        })
                    }
                })

                put("microLoans", JSONArray().apply {
                    state.microLoans.forEach { loan ->
                        put(JSONObject().apply {
                            put("id", loan.id)
                            put("tripCode", loan.tripCode)
                            put("lenderUid", loan.lenderUid)
                            put("lenderName", loan.lenderName)
                            put("borrowerUid", loan.borrowerUid)
                            put("borrowerName", loan.borrowerName)
                            put("reason", loan.reason)
                            put("amount", loan.amount)
                            put("isSettled", loan.isSettled)
                            put("timestamp", loan.timestamp)
                            if (loan.settledAt != null) put("settledAt", loan.settledAt)
                            else put("settledAt", JSONObject.NULL)
                        })
                    }
                })

                put("notifiedExpenseIds", JSONArray(state.notifiedExpenseIds.toList()))
                put("backfilledKeys", JSONArray(state.backfilledKeys.toList()))
            }

            val tmp = File(context.filesDir, "hissab_state_v2.json.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            tmp.renameTo(stateFile)
        } catch (_: Exception) {
            // Best-effort offline write; never crash UI thread
        }
    }

    private fun <T> JSONArray?.toListOfObjects(mapper: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        val list = ArrayList<T>(length())
        for (i in 0 until length()) {
            val obj = optJSONObject(i) ?: continue
            list.add(mapper(obj))
        }
        return list
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val list = ArrayList<String>(length())
        for (i in 0 until length()) {
            val v = optString(i)
            if (v.isNotBlank()) list.add(v)
        }
        return list
    }
}
