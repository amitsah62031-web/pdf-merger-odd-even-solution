package com.example.pdfmergerpro

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object Notifier {
    private const val CHANNEL = "recharge"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("notify", Context.MODE_PRIVATE)

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Recharge requests", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun base(ctx: Context, title: String, text: String) =
        NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .setPriority(NotificationCompat.PRIORITY_HIGH)

    private fun show(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    private fun actionIntent(ctx: Context, t: Backend.Topup, approve: Boolean): PendingIntent {
        val i = Intent(ctx, TopupActionReceiver::class.java)
            .setAction(if (approve) "APPROVE" else "REJECT")
            .putExtra("id", t.id).putExtra("uid", t.uid).putExtra("email", t.email)
            .putExtra("amount", t.amount).putExtra("utr", t.utr).putExtra("approve", approve)
        return PendingIntent.getBroadcast(
            ctx, (t.id + approve).hashCode(), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    /** Admin notification with Approve / Reject buttons. */
    fun postRequest(ctx: Context, t: Backend.Topup, extra: String = "") {
        ensureChannel(ctx)
        val b = base(ctx, "Recharge request: ₹${t.amount}", "${t.email} • UTR ${t.utr}$extra")
            .addAction(0, "Approve", actionIntent(ctx, t, true))
            .addAction(0, "Reject", actionIntent(ctx, t, false))
        show(ctx, t.id.hashCode(), b)
    }

    fun postDone(ctx: Context, id: Int, text: String) {
        ensureChannel(ctx)
        show(ctx, id, base(ctx, "Recharge request", text).setTimeoutAfter(20000))
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<NotifyWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("recharge_notify", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun checkNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<NotifyWorker>().build())
    }

    suspend fun check(ctx: Context) {
        if (!Backend.ready(ctx) || !Backend.loggedIn) return
        ensureChannel(ctx)
        val p = prefs(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (Backend.email.equals(Config.ADMIN_EMAIL, ignoreCase = true)) {
            val key = "admin_seen_" + Backend.uid
            val seen = p.getStringSet(key, emptySet())!!.toSet()
            val pending = Backend.pendingTopups()
            val ids = pending.map { it.id }.toSet()
            for (t in pending) if (t.id !in seen) postRequest(ctx, t)
            for (gone in seen - ids) nm.cancel(gone.hashCode()) // handled elsewhere (e.g. approved in the app)
            p.edit().putStringSet(key, ids).apply()
        } else {
            val key = "user_seen_" + Backend.uid
            val rows = Backend.myTopupsAll().filter { it.status != "pending" }
            val keys = rows.map { it.id + ":" + it.status }.toSet()
            if (!p.contains(key)) { // first run: do not announce old requests
                p.edit().putStringSet(key, keys).apply()
                return
            }
            val seen = p.getStringSet(key, emptySet())!!.toSet()
            for (r in rows) {
                if ((r.id + ":" + r.status) in seen) continue
                if (r.status == "approved") {
                    postDone(ctx, r.id.hashCode(), "Recharge approved ✓ ₹${r.amount} has been added to your wallet.")
                } else {
                    postDone(ctx, r.id.hashCode(), "Your ₹${r.amount} recharge request (UTR ${r.utr}) was rejected. Please contact support.")
                }
            }
            p.edit().putStringSet(key, seen + keys).apply()
        }
    }
}

class NotifyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        try {
            Notifier.check(applicationContext)
        } catch (_: Exception) {
        }
        return Result.success()
    }
}

class TopupActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val t = Backend.Topup(
            id, intent.getStringExtra("uid") ?: "", intent.getStringExtra("email") ?: "",
            intent.getLongExtra("amount", 0L), intent.getStringExtra("utr") ?: ""
        )
        val approve = intent.getBooleanExtra("approve", false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Backend.decide(t, approve)
                Notifier.postDone(
                    ctx, t.id.hashCode(),
                    if (approve) "Approved ✓ ₹${t.amount} added for ${t.email}" else "Rejected the ₹${t.amount} request from ${t.email}"
                )
            } catch (e: Exception) {
                Notifier.postRequest(ctx, t, "\nFailed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
