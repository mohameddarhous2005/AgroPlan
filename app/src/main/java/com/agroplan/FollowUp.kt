package com.agroplan
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

const val ACTION_FOLLOW_DONE = "com.agroplan.ACTION_FOLLOW_DONE"
const val ACTION_FOLLOW_SKIP = "com.agroplan.ACTION_FOLLOW_SKIP"

fun scheduleFollowUp(ctx: Context, t: JSONObject) {
    val work = OneTimeWorkRequestBuilder<FollowUpWorker>()
        .setInitialDelay(t.getLong("followUpDays"), TimeUnit.DAYS)
        .setInputData(workDataOf("id" to t.getString("id"), "ar" to t.getString("ar"), "en" to t.getString("en")))
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(t.getString("id"), ExistingWorkPolicy.REPLACE, work)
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
        nm.cancel(notifId)
    }
}

class FollowUpWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext.localized()
        val id = inputData.getString("id") ?: return Result.failure()
        val notifId = id.hashCode()
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("follow", c.getString(R.string.app), NotificationManager.IMPORTANCE_DEFAULT))

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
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
            .setAutoCancel(true)
            .addAction(doneAction)
            .addAction(skipAction)
            .build()
        nm.notify(notifId, n)
        return Result.success()
    }
}
