package com.agroplan
import android.app.*
import android.content.Context
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

fun scheduleFollowUp(ctx: Context, t: JSONObject) {
    val work = OneTimeWorkRequestBuilder<FollowUpWorker>()
        .setInitialDelay(t.getLong("followUpDays"), TimeUnit.DAYS)
        .setInputData(workDataOf("id" to t.getString("id"), "ar" to t.getString("ar"), "en" to t.getString("en")))
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(t.getString("id"), ExistingWorkPolicy.REPLACE, work)
}

class FollowUpWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val c = applicationContext.localized()
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("follow", c.getString(R.string.app), NotificationManager.IMPORTANCE_DEFAULT))
        val n = Notification.Builder(applicationContext, "follow")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(c.getString(R.string.follow))
            .setContentText(inputData.getString(c.lang()))
            .build()
        nm.notify(inputData.getString("id").hashCode(), n)
        return Result.success()
    }
}
