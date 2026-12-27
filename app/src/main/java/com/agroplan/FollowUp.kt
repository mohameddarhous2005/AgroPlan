package com.agroplan
import android.Manifest
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

const val ACTION_FOLLOW_DONE = "com.agroplan.ACTION_FOLLOW_DONE"
const val ACTION_FOLLOW_SKIP = "com.agroplan.ACTION_FOLLOW_SKIP"

fun scheduleFollowUp(ctx: Context, t: JSONObject) {
    val id = t.optString("id", "spray_followup")
    val delayDays = t.optLong("followUpDays", 7L).coerceAtLeast(1L)
    val work = OneTimeWorkRequestBuilder<FollowUpWorker>()
        .setInitialDelay(delayDays, TimeUnit.DAYS)
        .setInputData(workDataOf("id" to id, "ar" to t.optString("ar"), "en" to t.optString("en")))
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, work)
}

fun testFollowUpNow(ctx: Context, id: String = "test_notif", arText: String = "تجربة إشعار متابعة الرش", enText: String = "Test follow-up notification") {
    val work = OneTimeWorkRequestBuilder<FollowUpWorker>()
        .setInputData(workDataOf("id" to id, "ar" to arText, "en" to enText))
        .build()
    WorkManager.getInstance(ctx).enqueue(work)
}

class FollowUpActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val notifId = intent.getIntExtra("notifId", id.hashCode())
        val prefs = context.prefs()
        when (intent.action) {
            ACTION_FOLLOW_DONE -> prefs.edit().putString("follow_status_$id", "done").apply()
            ACTION_FOLLOW_SKIP -> prefs.edit().putString("follow_status_$id", "skipped").apply()
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(notifId)
    }
}

class FollowUpWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext.localized()
        val id = inputData.getString("id") ?: return Result.failure()
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }

        val notifId = id.hashCode()
        val nm = c.getSystemService(NotificationManager::class.java) ?: return Result.failure()
        nm.createNotificationChannel(
            NotificationChannel("follow", c.getString(R.string.app), NotificationManager.IMPORTANCE_DEFAULT)
        )

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(
            applicationContext,
            notifId,
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            flags
        )
        val donePi = PendingIntent.getBroadcast(
            applicationContext,
            notifId + 1,
            Intent(applicationContext, FollowUpActionReceiver::class.java)
                .setAction(ACTION_FOLLOW_DONE)
                .putExtra("id", id)
                .putExtra("notifId", notifId),
            flags
        )
        val skipPi = PendingIntent.getBroadcast(
            applicationContext,
            notifId + 2,
            Intent(applicationContext, FollowUpActionReceiver::class.java)
                .setAction(ACTION_FOLLOW_SKIP)
                .putExtra("id", id)
                .putExtra("notifId", notifId),
            flags
        )

        val ar = c.lang() == "ar"
        val doneAction = Notification.Action.Builder(
            Icon.createWithResource(applicationContext, android.R.drawable.checkbox_on_background),
            if (ar) "تم" else "Done",
            donePi
        ).build()
        val skipAction = Notification.Action.Builder(
            Icon.createWithResource(applicationContext, android.R.drawable.ic_menu_close_clear_cancel),
            if (ar) "تخطي" else "Skip",
            skipPi
        ).build()

        val n = Notification.Builder(applicationContext, "follow")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(c.getString(R.string.follow))
            .setContentText(inputData.getString(c.lang()))
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .addAction(doneAction)
            .addAction(skipAction)
            .build()

        try {
            nm.notify(notifId, n)
        } catch (_: SecurityException) {
            return Result.success()
        }
        return Result.success()
    }
}
