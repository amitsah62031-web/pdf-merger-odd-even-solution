package com.example.pdfmergerpro

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

object Backend {
    fun ready(ctx: Context) = FirebaseApp.getApps(ctx).isNotEmpty()

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    val loggedIn get() = auth.currentUser != null
    fun logout() = auth.signOut()
    val email get() = auth.currentUser?.email ?: ""
    val uid get() = auth.currentUser?.uid ?: ""

    data class Topup(val id: String, val uid: String, val email: String, val amount: Long, val utr: String)

    data class UpdateInfo(
        val versionCode: Long, val versionName: String, val apkUrl: String,
        val mandatory: Boolean, val message: String
    )

    fun currentVersion(ctx: Context): Long =
        androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        )

    suspend fun getUpdate(): UpdateInfo? {
        val d = db.collection("config").document("update").get().await()
        if (!d.exists()) return null
        return UpdateInfo(
            d.getLong("versionCode") ?: 0L, d.getString("versionName") ?: "",
            d.getString("apkUrl") ?: "", d.getBoolean("mandatory") ?: false,
            d.getString("message") ?: ""
        )
    }

    suspend fun setUpdate(u: UpdateInfo) {
        db.collection("config").document("update").set(
            mapOf(
                "versionCode" to u.versionCode, "versionName" to u.versionName,
                "apkUrl" to u.apkUrl, "mandatory" to u.mandatory, "message" to u.message
            )
        ).await()
    }

    data class Txn(val amount: Long, val note: String, val at: Long)
    data class MyTopup(val amount: Long, val utr: String, val status: String, val at: Long)
    data class Support(val phone: String, val whatsapp: String, val email: String)

    suspend fun history(): List<Txn> =
        ref().collection("history").orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
            .get().await().documents.map { d ->
                Txn(d.getLong("amount") ?: 0L, d.getString("note") ?: "", d.getLong("createdAt") ?: 0L)
            }

    data class UserTopup(val id: String, val amount: Long, val utr: String, val status: String)

    suspend fun myTopupsAll(): List<UserTopup> =
        db.collection("topups").whereEqualTo("uid", auth.currentUser!!.uid)
            .get().await().documents.map { d ->
                UserTopup(d.id, d.getLong("amount") ?: 0L, d.getString("utr") ?: "", d.getString("status") ?: "")
            }

    suspend fun myTopups(): List<MyTopup> =
        db.collection("topups").whereEqualTo("uid", auth.currentUser!!.uid)
            .get().await().documents.map { d ->
                MyTopup(d.getLong("amount") ?: 0L, d.getString("utr") ?: "",
                    d.getString("status") ?: "", d.getLong("createdAt") ?: 0L)
            }.sortedByDescending { it.at }.take(10)

    suspend fun getNotice(): String =
        db.collection("config").document("notice").get().await().getString("text") ?: ""

    suspend fun setNotice(text: String) {
        db.collection("config").document("notice")
            .set(mapOf("text" to text.trim(), "updatedAt" to System.currentTimeMillis())).await()
    }

    suspend fun getSupport(): Support {
        val d = db.collection("config").document("support").get().await()
        return Support(d.getString("phone") ?: "", d.getString("whatsapp") ?: "", d.getString("email") ?: "")
    }

    suspend fun setSupport(x: Support) {
        db.collection("config").document("support")
            .set(mapOf("phone" to x.phone.trim(), "whatsapp" to x.whatsapp.trim(), "email" to x.email.trim())).await()
    }

    suspend fun getUpi(): String =
        db.collection("config").document("payment").get().await()
            .getString("upi")?.takeIf { it.isNotBlank() } ?: Config.UPI_ID

    suspend fun setUpi(upi: String) {
        db.collection("config").document("payment").set(mapOf("upi" to upi.trim())).await()
    }

    suspend fun requestTopup(amount: Long, utr: String) {
        val u = auth.currentUser!!
        db.collection("topups").add(
            mapOf(
                "uid" to u.uid, "email" to (u.email ?: ""), "amount" to amount,
                "utr" to utr, "status" to "pending", "createdAt" to System.currentTimeMillis()
            )
        ).await()
    }

    suspend fun pendingTopups(): List<Topup> =
        db.collection("topups").whereEqualTo("status", "pending").get().await().documents.map { d ->
            Topup(d.id, d.getString("uid") ?: "", d.getString("email") ?: "",
                d.getLong("amount") ?: 0L, d.getString("utr") ?: "")
        }

    suspend fun decide(t: Topup, approve: Boolean) {
        val tr = db.collection("topups").document(t.id)
        val ur = db.collection("users").document(t.uid)
        val hr = ur.collection("history").document()
        db.runTransaction { tx ->
            val st = tx.get(tr).getString("status")
            if (st != "pending") throw IllegalStateException("This request has already been processed")
            if (approve) {
                val cur = tx.get(ur).getLong("balance") ?: 0L
                tx.set(ur, mapOf("balance" to cur + t.amount), SetOptions.merge())
                tx.set(hr, mapOf("type" to "credit", "amount" to t.amount,
                    "note" to "UPI recharge (UTR ${t.utr})", "createdAt" to System.currentTimeMillis()))
            }
            tx.update(tr, "status", if (approve) "approved" else "rejected")
            null
        }.await()
    }

    suspend fun signUp(email: String, pass: String) {
        val r = auth.createUserWithEmailAndPassword(email.trim(), pass).await()
        db.collection("users").document(r.user!!.uid)
            .set(mapOf("email" to email.trim(), "balance" to 0L)).await()
    }

    suspend fun login(email: String, pass: String) {
        auth.signInWithEmailAndPassword(email.trim(), pass).await()
    }

    suspend fun reset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    private fun ref() = db.collection("users").document(auth.currentUser!!.uid)

    suspend fun balance(): Long = ref().get().await().getLong("balance") ?: 0L

    /** delta > 0 adds money, delta < 0 deducts. Fails if balance would go below zero. */
    suspend fun change(delta: Long, note: String = "Merge PDF") {
        val r = ref()
        val h = r.collection("history").document()
        db.runTransaction { tx ->
            val cur = tx.get(r).getLong("balance") ?: 0L
            if (cur + delta < 0) throw IllegalStateException("Insufficient balance. Please recharge your wallet first.")
            tx.set(r, mapOf("balance" to cur + delta), SetOptions.merge())
            tx.set(h, mapOf("type" to (if (delta < 0) "debit" else "credit"), "amount" to delta,
                "note" to note, "createdAt" to System.currentTimeMillis()))
            null
        }.await()
    }
}
