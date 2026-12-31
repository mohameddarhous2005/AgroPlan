package com.agroplan

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
private const val DRIVE_SYNC_NAME = "agro_drive_rest_sync"
private const val DRIVE_FILE_ID = "brain_drive_rest_file_id"
private const val DRIVE_SYNC_ENABLED = "brain_drive_rest_enabled"
private const val DRIVE_SYNC_ERROR = "brain_drive_rest_last_error"
private const val DRIVE_FILE_NAME = "AgroPlan_Brain_Memory.json"

fun isDirectDriveEnabled(context: Context): Boolean =
    context.prefs().getBoolean(DRIVE_SYNC_ENABLED, false)

fun driveAuthorizationRequest(): AuthorizationRequest =
    AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
        .build()

fun scheduleDirectDriveSync(context: Context) {
    if (!context.prefs().getBoolean(DRIVE_SYNC_ENABLED, false)) return
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
    val request = OneTimeWorkRequestBuilder<DirectDriveSyncWorker>()
        .setConstraints(constraints)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        "$DRIVE_SYNC_NAME-now",
        ExistingWorkPolicy.KEEP,
        request
    )
}

fun scheduleDirectDrivePeriodicSync(context: Context) {
    if (!context.prefs().getBoolean(DRIVE_SYNC_ENABLED, false)) return
    val request = PeriodicWorkRequestBuilder<DirectDriveSyncWorker>(1, TimeUnit.DAYS)
        .setConstraints(
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        )
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        DRIVE_SYNC_NAME,
        ExistingPeriodicWorkPolicy.UPDATE,
        request
    )
}

suspend fun syncDirectDriveNow(context: Context, accessToken: String): Pair<Boolean, String> =
    withContext(Dispatchers.IO) {
        try {
            val preferences = context.prefs()
            preferences.edit().putBoolean(DRIVE_SYNC_ENABLED, true).apply()
            val apiFileId = preferences.getString(DRIVE_FILE_ID, "").orEmpty()
            var fileId = apiFileId.takeIf(String::isNotBlank)
            if (fileId == null) {
                fileId = findAppFile(accessToken)
            }

            if (fileId != null) {
                val remote = driveRequest(
                    accessToken,
                    "GET",
                    "https://www.googleapis.com/drive/v3/files/${encodePath(fileId)}?alt=media"
                )
                if (remote.first in 200..299 && remote.second.trim().startsWith("{")) {
                    val merge = AgroBrain.mergeFromJson(context, remote.second)
                    if (merge.isFailure) {
                        return@withContext false to "تعذّر دمج ملف Drive: ${merge.exceptionOrNull()?.message ?: "JSON غير صالح"}"
                    }
                } else if (remote.first in 200..299) {
                    return@withContext false to "ملف Drive موجود لكنه لا يحتوي على App Brain JSON صالح؛ لم يتم استبداله."
                } else if (remote.first != 404) {
                    return@withContext false to httpError("قراءة ملف Drive", remote.first, remote.second)
                } else {
                    fileId = null
                }
            }

            val payload = AgroBrain.exportJson(context)
            if (fileId == null) {
                val created = createAppFile(accessToken, payload)
                if (created.first !in 200..299) {
                    return@withContext false to httpError("إنشاء ملف Drive", created.first, created.second)
                }
                val createdId = JSONObject(created.second).optString("id")
                if (createdId.isBlank()) return@withContext false to "لم يُرجع Drive معرّف الملف الجديد."
                fileId = createdId
            } else {
                val updated = driveRequest(
                    accessToken,
                    "PATCH",
                    "https://www.googleapis.com/upload/drive/v3/files/${encodePath(fileId)}?uploadType=media",
                    payload,
                    "application/json; charset=UTF-8"
                )
                if (updated.first !in 200..299) {
                    return@withContext false to httpError("تحديث ملف Drive", updated.first, updated.second)
                }
            }

            preferences.edit()
                .putString(DRIVE_FILE_ID, fileId)
                .putBoolean(DRIVE_SYNC_ENABLED, true)
                .putLong("brain_last_drive_sync", System.currentTimeMillis())
                .remove(DRIVE_SYNC_ERROR)
                .apply()
            scheduleDirectDrivePeriodicSync(context)
            true to "تم حفظ ومزامنة آخر تحديث على Google Drive."
        } catch (e: Exception) {
            context.prefs().edit()
                .putString(DRIVE_SYNC_ERROR, e.localizedMessage ?: e.javaClass.simpleName)
                .apply()
            false to "فشلت مزامنة Google Drive: ${e.localizedMessage ?: e.javaClass.simpleName}"
        }
    }

private fun findAppFile(accessToken: String): String? {
    val query = "name = '$DRIVE_FILE_NAME' and trashed = false"
    val url = "https://www.googleapis.com/drive/v3/files?q=" +
        URLEncoder.encode(query, "UTF-8") +
        "&spaces=drive&pageSize=10&fields=files(id,name)"
    val result = driveRequest(accessToken, "GET", url)
    if (result.first !in 200..299) throw IllegalStateException(httpError("البحث في Drive", result.first, result.second))
    val files = JSONObject(result.second).optJSONArray("files") ?: return null
    return if (files.length() > 0) files.optJSONObject(0)?.optString("id")?.takeIf(String::isNotBlank) else null
}

private fun createAppFile(accessToken: String, payload: String): Pair<Int, String> {
    val boundary = "AgroPlan-${UUID.randomUUID()}"
    val metadata = JSONObject().put("name", DRIVE_FILE_NAME).put("mimeType", "application/json")
    val body = buildString {
        append("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
        append(metadata.toString())
        append("\r\n--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
        append(payload)
        append("\r\n--$boundary--")
    }
    return driveRequest(
        accessToken,
        "POST",
        "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name",
        body,
        "multipart/related; boundary=$boundary"
    )
}

private fun driveRequest(
    accessToken: String,
    method: String,
    url: String,
    body: String? = null,
    contentType: String? = null
): Pair<Int, String> {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 60_000
        readTimeout = 60_000
        setRequestProperty("Authorization", "Bearer $accessToken")
        setRequestProperty("Accept", "application/json")
        if (body != null) {
            doOutput = true
            setRequestProperty("Content-Type", contentType ?: "application/json; charset=UTF-8")
        }
    }
    return try {
        if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
    } finally {
        connection.disconnect()
    }
}

private fun encodePath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun httpError(action: String, code: Int, response: String): String {
    val detail = runCatching {
        JSONObject(response).optJSONObject("error")?.optString("message").orEmpty()
    }.getOrDefault("")
    return "$action: HTTP $code${if (detail.isBlank()) "" else " — $detail"}"
}

class DirectDriveSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!context.prefs().getBoolean(DRIVE_SYNC_ENABLED, false)) return Result.success()
        return try {
            val authorization = Tasks.await(
                Identity.getAuthorizationClient(context).authorize(driveAuthorizationRequest()),
                30,
                TimeUnit.SECONDS
            )
            if (authorization.hasResolution()) {
                context.prefs().edit()
                    .putString(DRIVE_SYNC_ERROR, "تحتاج إلى فتح التطبيق لإعادة تأكيد صلاحية Google Drive.")
                    .apply()
                return Result.success()
            }
            val token = authorization.accessToken
            if (token.isNullOrBlank()) {
                context.prefs().edit().putString(DRIVE_SYNC_ERROR, "لم يُصدر Google رمز وصول للمزامنة.").apply()
                return Result.retry()
            }
            val result = syncDirectDriveNow(context, token)
            if (result.first) Result.success()
            else {
                context.prefs().edit().putString(DRIVE_SYNC_ERROR, result.second).apply()
                Result.retry()
            }
        } catch (e: Exception) {
            context.prefs().edit()
                .putString(DRIVE_SYNC_ERROR, e.localizedMessage ?: e.javaClass.simpleName)
                .apply()
            Result.retry()
        }
    }
}
