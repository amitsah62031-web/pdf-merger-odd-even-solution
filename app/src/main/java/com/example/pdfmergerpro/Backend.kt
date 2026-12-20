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
            if (cur + delta < 0) throw IllegalStateException("Balance kam hai. Pehle wallet recharge karein.")
            tx.set(r, mapOf("balance" to cur + delta), SetOptions.merge())
            null
        }.await()
    }
}
