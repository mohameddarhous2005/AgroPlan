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
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

const val ACTION_FOLLOW_DONE = "com.agroplan.ACTION_FOLLOW_DONE"
const val ACTION_FOLLOW_SKIP = "com.agroplan.ACTION_FOLLOW_SKIP"
private const val PLAN_REVIEW_KEY = "agro_plan_review"
private const val PHOTO_CLEANUP_WORK_NAME = "agro_photo_history_cleanup"

fun schedulePhotoHistoryCleanup(context: Context) {
    val request = PeriodicWorkRequestBuilder<PhotoHistoryCleanupWorker>(1, TimeUnit.DAYS).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        PHOTO_CLEANUP_WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        request
    )
}

fun scheduleFollowUp(ctx: Context, t: JSONObject) {
    val id = t.optString("id", "spray_followup")
    val plotId = PlotStore.activePlotId(ctx)
    val uniqueName = if (plotId.isNullOrBlank()) id else "${plotId}_$id"
    val delayDays = t.optLong("followUpDays", 7L).coerceAtLeast(1L)
    val metadata = JSONObject(ctx.prefs().getString("follow_meta_v1", "{}") ?: "{}")
        .put(
            id,
            JSONObject()
                .put("cropId", t.optString("cropId"))
                .put("month", t.optInt("month"))
                .put("title", t.optString(ctx.lang()))
                .put("body", t.optString(ctx.lang()))
                .put("createdAt", System.currentTimeMillis())
                .put("read", false)
        )
    ctx.prefs().edit()
        .putString("follow_status_$id", "pending")
        .putString("follow_meta_v1", metadata.toString())
        .apply()
    val work = PeriodicWorkRequestBuilder<FollowUpWorker>(1, TimeUnit.DAYS)
        .setInitialDelay(delayDays, TimeUnit.DAYS)
        .addTag("plot_$plotId")
        .setInputData(
            workDataOf(
                "id" to id,
                "plotId" to plotId,
                "ar" to t.optString("ar"),
                "en" to t.optString("en"),
                "cropId" to t.optString("cropId"),
                "repeat" to true
            )
        )
        .build()
    WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(uniqueName, ExistingPeriodicWorkPolicy.UPDATE, work)
}

fun schedulePlanReview(ctx: Context) {
    PlotStore.load(ctx).plots.forEach { plot ->
        val plotContext = PlotStore.inPlot(ctx, plot.id) ?: return@forEach
        schedulePlanReviewForPlot(plotContext, plot.id)
    }
}

private fun schedulePlanReviewForPlot(ctx: Context, plotId: String) {
    val prefs = ctx.prefs()
    val now = System.currentTimeMillis()
    val intervalDays = ctx.uiSettingsRepository().load().visualProfile().planReviewIntervalDays
    var dueAt = prefs.getLong("plan_review_due_at", 0L)
    if (dueAt == 0L) {
        dueAt = now + TimeUnit.DAYS.toMillis(intervalDays)
        prefs.edit().putLong("plan_review_due_at", dueAt).apply()
    }
    val cycle = prefs.getInt("plan_review_cycle", 0)
    val request = OneTimeWorkRequestBuilder<PlanReviewWorker>()
        .setInitialDelay((dueAt - now).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
        .addTag("plot_$plotId")
        .setInputData(workDataOf("plotId" to plotId))
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(
        "$PLAN_REVIEW_KEY-$plotId-$cycle",
        ExistingWorkPolicy.KEEP,
        request
    )
}

fun scheduleWeatherAlerts(ctx: Context) {
    PlotStore.load(ctx).plots.forEach { plot ->
        val plotContext = PlotStore.inPlot(ctx, plot.id) ?: return@forEach
        scheduleWeatherAlertsForPlot(plotContext, plot.id)
    }
}

private fun scheduleWeatherAlertsForPlot(ctx: Context, plotId: String) {
    val prefs = ctx.prefs()
    val now = System.currentTimeMillis()
    val intervalHours = ctx.uiSettingsRepository().load().visualProfile().weatherPollingIntervalHours
    var dueAt = prefs.getLong("weather_alert_due_at", 0L)
    if (dueAt == 0L) {
        dueAt = now + TimeUnit.HOURS.toMillis(intervalHours)
        prefs.edit().putLong("weather_alert_due_at", dueAt).apply()
    }
    val cycle = prefs.getInt("weather_alert_cycle", 0)
    val request = OneTimeWorkRequestBuilder<WeatherAlertWorker>()
        .setInitialDelay((dueAt - now).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
        .addTag("plot_$plotId")
        .setInputData(workDataOf("plotId" to plotId))
        .build()
    WorkManager.getInstance(ctx).enqueueUniqueWork(
        "agro_weather_alert-$plotId-$cycle",
        ExistingWorkPolicy.KEEP,
        request
    )
}

fun refreshPowerAwareSchedules(context: Context) {
    val manager = WorkManager.getInstance(context)
    val profile = context.uiSettingsRepository().load().visualProfile()
    val now = System.currentTimeMillis()
    PlotStore.load(context).plots.forEach { plot ->
        val plotContext = PlotStore.inPlot(context, plot.id) ?: return@forEach
        val preferences = plotContext.prefs()
        val planCycle = preferences.getInt("plan_review_cycle", 0)
        val weatherCycle = preferences.getInt("weather_alert_cycle", 0)
        manager.cancelUniqueWork("$PLAN_REVIEW_KEY-${plot.id}-$planCycle")
        manager.cancelUniqueWork("agro_weather_alert-${plot.id}-$weatherCycle")
        preferences.edit()
            .putLong(
                "plan_review_due_at",
                now + TimeUnit.DAYS.toMillis(profile.planReviewIntervalDays)
            )
            .putInt("plan_review_cycle", planCycle + 1)
            .putLong(
                "weather_alert_due_at",
                now + TimeUnit.HOURS.toMillis(profile.weatherPollingIntervalHours)
            )
            .putInt("weather_alert_cycle", weatherCycle + 1)
            .apply()
        schedulePlanReviewForPlot(plotContext, plot.id)
        scheduleWeatherAlertsForPlot(plotContext, plot.id)
    }
}

class PhotoHistoryCleanupWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = try {
        var failures = 0
        PlotStore.load(applicationContext).plots.forEach { plot ->
            val plotContext = PlotStore.inPlot(applicationContext, plot.id) ?: return@forEach
            val result = PhotoHistory.expireOldPhotos(plotContext)
            failures += result.failures
            if (result.failures == 0) {
                plotContext.prefs().edit().remove("photo_history_cleanup_error").apply()
            } else {
                plotContext.prefs().edit()
                    .putString("photo_history_cleanup_error", "${result.failures} photo(s) could not be deleted")
                    .apply()
            }
        }
        if (failures == 0) Result.success() else Result.retry()
    } catch (e: Exception) {
        applicationContext.prefs().edit()
            .putString("photo_history_cleanup_error", e.localizedMessage ?: e.javaClass.simpleName)
            .apply()
        Result.retry()
    }
}

fun sendSevereWeatherNotification(ctx: Context, id: String, title: String, body: String) {
    if (!ctx.prefs().getBoolean("notifications_enabled", true)) return
    if (Build.VERSION.SDK_INT >= 33 &&
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return

    val alertKey = "weather_alert_${id}"
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).format(java.util.Date())
    if (ctx.prefs().getString(alertKey, "") == today) return

    val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel("weather_alerts", ctx.getString(R.string.app), NotificationManager.IMPORTANCE_HIGH)
    )
    val weatherRows = JSONArray(ctx.prefs().getString("weather_notices_v1", "[]") ?: "[]")
    weatherRows.put(
        JSONObject()
            .put("id", id)
            .put("title", title)
            .put("body", body)
            .put("createdAt", System.currentTimeMillis())
            .put("read", false)
    )
    while (weatherRows.length() > 30) weatherRows.remove(0)
    ctx.prefs().edit().putString("weather_notices_v1", weatherRows.toString()).apply()
    val plotId = PlotStore.activePlotId(ctx).orEmpty()
    val openPending = PendingIntent.getActivity(
        ctx,
        "$plotId|weather|$id".hashCode(),
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("route", "weather")
            .putExtra("plotId", plotId)
            .putExtra("noticeId", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(ctx, "weather_alerts")
        .setSmallIcon(android.R.drawable.ic_dialog_alert)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setContentIntent(openPending)
        .setAutoCancel(true)
        .build()
    manager.notify(alertKey.hashCode(), notification)
    ctx.prefs().edit().putString(alertKey, today).apply()
}

fun sendDiseaseAlertNotification(ctx: Context, alert: OutbreakAlert) {
    if (alert.source != "official" || alert.plotId != PlotStore.activePlotId(ctx) ||
        alert.sources.isEmpty() ||
        alert.sources.any { it.status != KnowledgeVerification.OFFICIAL_VERIFIED }
    ) return
    if (!ctx.prefs().getBoolean("notifications_enabled", true)) return
    if (Build.VERSION.SDK_INT >= 33 &&
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return

    val localized = ctx.localized()
    val cropKey = AgroBrain.normalizeAr(alert.crop).ifBlank { "general" }
    val channelId = "disease_${Integer.toHexString(cropKey.hashCode())}"
    val alertKey = "disease_alert_${alert.crop.hashCode()}_${alert.title.hashCode()}"
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).format(java.util.Date())
    if (ctx.prefs().getString(alertKey, "") == today) return

    val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) {
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                if (ctx.lang() == "ar") "مخاطر زراعية: ${alert.crop}" else "Crop risks: ${alert.crop}",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = if (ctx.lang() == "ar") {
                    "تنبيهات الأمراض والآفات الخاصة بمحصول ${alert.crop}"
                } else {
                    "Disease and pest alerts for ${alert.crop}"
                }
            }
        )
    }
    val body = buildString {
        append(alert.description.ifBlank { alert.prevention })
        if (alert.area.isNotBlank()) append(" • ${if (ctx.lang() == "ar") "المنطقة" else "Area"}: ${alert.area}")
        if (alert.prevention.isNotBlank() && alert.prevention != alert.description) {
            append("\n${if (ctx.lang() == "ar") "الوقاية" else "Prevention"}: ${alert.prevention}")
        }
    }
    val openPending = PendingIntent.getActivity(
        ctx,
        "${alert.plotId}|${alert.id}".hashCode(),
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("route", "outbreak")
            .putExtra("plotId", alert.plotId)
            .putExtra("cropId", alert.crop)
            .putExtra("alertId", alert.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(localized, channelId)
        .setSmallIcon(android.R.drawable.ic_dialog_alert)
        .setContentTitle("${alert.crop} — ${alert.title}")
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setContentIntent(openPending)
        .setAutoCancel(true)
        .build()
    manager.notify(alertKey.hashCode(), notification)
    ctx.prefs().edit().putString(alertKey, today).apply()
}

fun sendOfficialUpdateNotification(ctx: Context, update: FarmUpdate) {
    if (!ctx.prefs().getBoolean("notifications_enabled", true)) return
    if (Build.VERSION.SDK_INT >= 33 &&
        ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
    val channelId = "official_updates"
    manager.createNotificationChannel(
        NotificationChannel(channelId, ctx.getString(R.string.app), NotificationManager.IMPORTANCE_DEFAULT)
    )
    val title = if (ctx.lang() == "ar") "تحديث رسمي جديد: ${update.cropName.ifBlank { update.cropId }}"
    else "Official update: ${update.cropName.ifBlank { update.cropId }}"
    val body = update.reason.ifBlank { update.proposedValue }
    val route = if (update.kind == "outbreak") "outbreak" else "official_update"
    val openPending = PendingIntent.getActivity(
        ctx,
        "${update.plotId}|${update.id}".hashCode(),
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("route", route)
            .putExtra("plotId", update.plotId)
            .putExtra("cropId", update.cropId)
            .putExtra("updateId", update.id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    manager.notify(
        "${update.plotId}|${update.id}".hashCode(),
        NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()
    )
}

class PlanReviewWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val plotId = inputData.getString("plotId")
        val ctx = if (plotId == null) applicationContext
        else PlotStore.inPlot(applicationContext, plotId) ?: return Result.success()
        return try {
            val now = System.currentTimeMillis()
            val refresh = OfficialUpdateFetcher.refresh(ctx)
            ctx.prefs().edit()
                .putLong("plan_review_last_ts", now)
                .putInt("plan_review_proposals_added", refresh.updatesAdded)
                .putInt("plan_review_sources_checked", refresh.checkedSources)
                .remove("plan_review_last_error")
                .apply()
            scheduleNextReview(ctx)
            Result.success()
        } catch (e: Exception) {
            ctx.prefs().edit().putString("plan_review_last_error", e.localizedMessage ?: e.javaClass.simpleName).apply()
            Result.retry()
        }
    }

    private fun scheduleNextReview(ctx: Context) {
        val dueAt = System.currentTimeMillis() +
            TimeUnit.DAYS.toMillis(ctx.uiSettingsRepository().load().visualProfile().planReviewIntervalDays)
        ctx.prefs().edit()
            .putLong("plan_review_due_at", dueAt)
            .putInt("plan_review_cycle", ctx.prefs().getInt("plan_review_cycle", 0) + 1)
            .apply()
        schedulePlanReview(ctx)
    }
}

class WeatherAlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val plotId = inputData.getString("plotId")
        val ctx = if (plotId == null) applicationContext
        else PlotStore.inPlot(applicationContext, plotId) ?: return Result.success()
        return try {
            if (ctx.prefs().getBoolean("notifications_enabled", true)) {
                val location = ctx.farmLocationOrLegacy()
                val forecast = withContext(Dispatchers.IO) { fetchWeatherForecast(location) }
                val day = forecast.days.first()
                val ar = ctx.lang() == "ar"
                val message = when {
                    day.high >= 38.0 -> if (ar) {
                        "موجة حر في ${location.name}: احمِ الشتلات والأشجار الصغيرة، وتجنب الرش وقت الذروة."
                    } else {
                        "Heat alert near ${location.name}: protect young plants and trees; avoid spraying in peak heat."
                    }
                    day.low <= 4.0 -> if (ar) {
                        "احتمال صقيع في ${location.name}: احمِ الشتلات والأشجار الصغيرة وأجّل الرش."
                    } else {
                        "Frost risk near ${location.name}: protect young plants and trees and postpone spraying."
                    }
                    else -> ""
                }
                if (message.isNotBlank()) {
                    sendSevereWeatherNotification(
                        ctx,
                        "farm_${location.latitude}_${location.longitude}_${day.date}",
                        if (ar) "تنبيه طقس للمزرعة" else "Farm weather alert",
                        message
                    )
                }
            }
            scheduleNextWeatherCheck(ctx)
            Result.success()
        } catch (e: Exception) {
            ctx.prefs().edit().putString("weather_alert_last_error", e.localizedMessage ?: e.javaClass.simpleName).apply()
            Result.retry()
        }
    }

    private fun scheduleNextWeatherCheck(ctx: Context) {
        val dueAt = System.currentTimeMillis() +
            TimeUnit.HOURS.toMillis(ctx.uiSettingsRepository().load().visualProfile().weatherPollingIntervalHours)
        ctx.prefs().edit()
            .putLong("weather_alert_due_at", dueAt)
            .putInt("weather_alert_cycle", ctx.prefs().getInt("weather_alert_cycle", 0) + 1)
            .apply()
        scheduleWeatherAlerts(ctx)
    }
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
        val plotId = intent.getStringExtra("plotId")
        val scopedContext = if (plotId == null) context else PlotStore.inPlot(context, plotId) ?: return
        val notifId = intent.getIntExtra("notifId", id.hashCode())
        val prefs = scopedContext.prefs()
        when (intent.action) {
            ACTION_FOLLOW_DONE -> prefs.edit().putString("follow_status_$id", "done").apply()
            ACTION_FOLLOW_SKIP -> prefs.edit().putString("follow_status_$id", "skipped").apply()
        }
        val uniqueName = if (plotId.isNullOrBlank()) id else "${plotId}_$id"
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(notifId)
    }
}

class FollowUpWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        val plotId = inputData.getString("plotId")
        val scopedContext = plotId?.let { PlotStore.inPlot(applicationContext, it) } ?: applicationContext
        if (plotId != null && scopedContext === applicationContext) return Result.success()
        val c = scopedContext.localized()
        val id = inputData.getString("id") ?: return Result.failure()
        val status = scopedContext.prefs().getString("follow_status_$id", "pending")
        if (status == "done" || status == "skipped") return Result.success()
        if (!scopedContext.prefs().getBoolean("notifications_enabled", true)) return Result.success()
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }

        val notifId = "${plotId.orEmpty()}|$id".hashCode()
        val nm = c.getSystemService(NotificationManager::class.java) ?: return Result.failure()
        nm.createNotificationChannel(
            NotificationChannel("follow", c.getString(R.string.app), NotificationManager.IMPORTANCE_DEFAULT)
        )

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(
            applicationContext,
            notifId,
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("route", "follow_up")
                .putExtra("plotId", plotId)
                .putExtra("cropId", inputData.getString("cropId"))
                .putExtra("itemId", id),
            flags
        )
        val donePi = PendingIntent.getBroadcast(
            applicationContext,
            notifId + 1,
            Intent(applicationContext, FollowUpActionReceiver::class.java)
                .setAction(ACTION_FOLLOW_DONE)
                .putExtra("id", id)
                .putExtra("plotId", plotId)
                .putExtra("notifId", notifId),
            flags
        )
        val skipPi = PendingIntent.getBroadcast(
            applicationContext,
            notifId + 2,
            Intent(applicationContext, FollowUpActionReceiver::class.java)
                .setAction(ACTION_FOLLOW_SKIP)
                .putExtra("id", id)
                .putExtra("plotId", plotId)
                .putExtra("notifId", notifId),
            flags
        )

        val ar = c.lang() == "ar"
        val doneAction = Notification.Action.Builder(
            Icon.createWithResource(applicationContext, android.R.drawable.checkbox_on_background),
            if (ar) "تم الرش" else "Sprayed",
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
