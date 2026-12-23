package com.example.pdfmergerpro

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

object Backend {
    fun ready(ctx: Context) = FirebaseApp.getApps(ctx).isNotEmpty()

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    val loggedIn get() = auth.currentUser != null
    fun logout() = auth.signOut()
    val email get() = auth.currentUser?.email ?: ""

    data class Topup(val id: String, val uid: String, val email: String, val amount: Long, val utr: String)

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
        db.runTransaction { tx ->
            val st = tx.get(tr).getString("status")
            if (st != "pending") throw IllegalStateException("This request has already been processed")
            if (approve) {
                val cur = tx.get(ur).getLong("balance") ?: 0L
                tx.set(ur, mapOf("balance" to cur + t.amount), SetOptions.merge())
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
    suspend fun change(delta: Long) {
        val r = ref()
        db.runTransaction { tx ->
            val cur = tx.get(r).getLong("balance") ?: 0L
            if (cur + delta < 0) throw IllegalStateException("Insufficient balance. Please recharge your wallet first.")
            tx.set(r, mapOf("balance" to cur + delta), SetOptions.merge())
            null
        }.await()
    }
}
