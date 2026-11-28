package com.wantok.savings

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.wantok.savings.data.*
import kotlinx.coroutines.flow.first
import java.util.Calendar
import java.util.concurrent.TimeUnit

class ReminderWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        if (!prefs.remindOn) return Result.success()
        val dao = Db.get(applicationContext).dao()
        val g = dao.groupOnce() ?: return Result.success()
        val k = dueIndex(g)
        val due = dateOf(g, k)
        val days = Math.round((due - startOfDay(System.currentTimeMillis())) / 86_400_000.0).toInt()
        if (days < 0 || days > prefs.remindDays) return Result.success()
        val key = "$due:$days"
        if (prefs.lastNotified == key) return Result.success()
        val order = orderOf(dao.turns().first(), dao.membersOnce())
        val whenText = when (days) { 0 -> "today"; 1 -> "tomorrow"; else -> "in $days days" }
        var text = "Contribution of ${money(g.currency, g.amount)} is due $whenText (${day(due)})."
        if (order.isNotEmpty()) text += " Payout this round: ${order[k % order.size].name}."
        showNotification(applicationContext, g.name, text)
        prefs.lastNotified = key
        return Result.success()
    }
}

fun showNotification(ctx: Context, title: String, text: String) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val nm = ctx.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
    }
    val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = NotificationCompat.Builder(ctx, "reminders")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(pi)
        .setAutoCancel(true)
        .build()
    nm.notify(1, n)
}

fun scheduleReminders(ctx: Context) {
    val now = Calendar.getInstance()
    val t = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
    }
    val req = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
        .setInitialDelay(t.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
        .build()
    WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.KEEP, req)
}
