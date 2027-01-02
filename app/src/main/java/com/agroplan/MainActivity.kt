package com.agroplan

import android.Manifest
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.net.HttpURLConnection
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

fun Context.lang(): String {
    val systemAppLanguage = if (Build.VERSION.SDK_INT >= 33) {
        getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
    } else ""
    val preferredLanguage = systemAppLanguage.takeIf { it.isNotBlank() }
        ?: prefs().getString("lang", "ar")
    return AppLanguage.fromTag(preferredLanguage).tag
}
fun Context.localized(): Context {
    val c = Configuration(resources.configuration)
    c.setLocale(Locale(lang())); c.setLayoutDirection(Locale(lang()))
    return createConfigurationContext(c)
}
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private val photoPathSaver = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { values -> mutableStateListOf<String>().apply { addAll(values) } }
)

fun String.num() = map { if (it.isDigit()) Character.getNumericValue(it).toString() else if (it == '\u066b') "." else it.toString() }.joinToString("").toDoubleOrNull() ?: 0.0

data class BitmapDecodeResult(
    val bitmap: Bitmap?,
    val error: String = "",
    val privateFilePath: String? = null
)

private fun copyImageToPrivateStorage(ctx: Context, uri: Uri): File {
    val sourceFile = if (uri.scheme == "file") uri.path?.let { File(it) } else null
    val privateRoot = ctx.filesDir.canonicalFile
    if (sourceFile != null && sourceFile.isFile &&
        sourceFile.canonicalPath.startsWith(privateRoot.path + File.separator)
    ) {
        return sourceFile
    }

    val directory = File(ctx.filesDir, "photo_imports")
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("تعذر إنشاء مجلد الصور الداخلي")
    }
    val destination = File(directory, "${UUID.randomUUID()}.image")
    try {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IOException("تعذر فتح الصورة؛ اخترها مرة أخرى.")
        input.use { stream ->
            destination.outputStream().use { output -> stream.copyTo(output) }
        }
        if (destination.length() == 0L) throw IOException("ملف الصورة فارغ.")
        return destination
    } catch (e: Exception) {
        destination.delete()
        throw e
    }
}

fun decodeSampledBitmap(ctx: Context, uri: Uri, maxDim: Int = 1024): BitmapDecodeResult {
    return try {
        val file = copyImageToPrivateStorage(ctx, uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return BitmapDecodeResult(null, "الملف المحدد ليس صورة صالحة أو أن الصورة تالفة.")
        }

        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > maxDim) sample *= 2
        val decoded = file.inputStream().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return BitmapDecodeResult(null, "تعذر فك ترميز الصورة؛ جرّب صورة أخرى.")

        val exif = ExifInterface(file.absolutePath)
        val rotation = exif?.rotationDegrees ?: 0
        val flipped = exif?.isFlipped ?: false
        if (rotation == 0 && !flipped) {
            BitmapDecodeResult(decoded, privateFilePath = file.absolutePath)
        } else {
            val matrix = Matrix().apply {
                if (flipped) postScale(-1f, 1f)
                if (rotation != 0) postRotate(rotation.toFloat())
            }
            val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (oriented !== decoded) decoded.recycle()
            BitmapDecodeResult(oriented, privateFilePath = file.absolutePath)
        }
    } catch (e: SecurityException) {
        BitmapDecodeResult(null, "لا توجد صلاحية لقراءة الصورة. اخترها مرة أخرى واسمح بالوصول.")
    } catch (e: IOException) {
        BitmapDecodeResult(null, "تعذرت قراءة بيانات الصورة: ${e.localizedMessage ?: "خطأ في الملف"}.")
    } catch (e: Exception) {
        BitmapDecodeResult(null, "تعذر تجهيز الصورة: ${e.localizedMessage ?: e.javaClass.simpleName}.")
    }
}

data class Region(val id: String, val ar: String, val en: String, val lat: String, val lon: String)

private val regions = listOf(
    Region("sharqia", "العاشر / الشرقية", "10th / Sharqia", "30.30", "31.74"),
    Region("cairo", "القاهرة / الجيزة", "Cairo / Giza", "30.04", "31.23"),
    Region("delta", "الدلتا / المنصورة", "Delta / Mansoura", "31.04", "31.38"),
    Region("alex", "الإسكندرية / الساحل", "Alexandria", "31.20", "29.92"),
    Region("upper", "الصعيد / أسيوط", "Upper Egypt", "27.18", "31.18")
)

data class ForecastHour(
    val time: String,
    val hour: Int,
    val temperature: Double,
    val rainProbability: Double,
    val wind: Double,
    val humidity: Double
) {
    val date: String get() = time.substringBefore('T')
}

data class ForecastDay(
    val date: String,
    val high: Double,
    val low: Double,
    val rainProbability: Double,
    val maxWind: Double,
    val avgHumidity: Double
)

data class WeatherForecast(
    val days: List<ForecastDay>,
    val hours: List<ForecastHour>,
    val timeZone: String = "Africa/Cairo"
)

fun regionForId(id: String): Region = regions.firstOrNull { it.id == id } ?: regions.first()

fun fetchWeatherForecast(region: Region): WeatherForecast {
    return fetchWeatherForecast(region.toFarmLocation())
}

fun fetchWeatherForecast(location: FarmLocation): WeatherForecast {
    val url = URL(
        "https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&hourly=precipitation_probability,wind_speed_10m,relative_humidity_2m,temperature_2m" +
            "&forecast_days=5&timezone=auto"
    )
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 20000
    }
    val response = try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IOException("Open-Meteo HTTP $code: ${body.take(120)}")
        JSONObject(body)
    } finally {
        connection.disconnect()
    }

    val daily = response.getJSONObject("daily")
    val hourly = response.getJSONObject("hourly")
    val times = hourly.getJSONArray("time")
    val hours = (0 until times.length()).mapNotNull { index ->
        val time = times.optString(index)
        val hour = time.substringAfter('T', "").take(2).toIntOrNull() ?: return@mapNotNull null
        ForecastHour(
            time = time,
            hour = hour,
            temperature = hourly.optJSONArray("temperature_2m")?.optDouble(index, 0.0) ?: 0.0,
            rainProbability = hourly.optJSONArray("precipitation_probability")?.optDouble(index, 0.0) ?: 0.0,
            wind = hourly.optJSONArray("wind_speed_10m")?.optDouble(index, 0.0) ?: 0.0,
            humidity = hourly.optJSONArray("relative_humidity_2m")?.optDouble(index, 0.0) ?: 0.0
        )
    }
    val dayTimes = daily.getJSONArray("time")
    val days = (0 until dayTimes.length()).map { index ->
        val date = dayTimes.getString(index)
        val dayHours = hours.filter { it.date == date }
        ForecastDay(
            date = date,
            high = daily.getJSONArray("temperature_2m_max").optDouble(index, 0.0),
            low = daily.getJSONArray("temperature_2m_min").optDouble(index, 0.0),
            rainProbability = daily.optJSONArray("precipitation_probability_max")?.optDouble(index, 0.0) ?: 0.0,
            maxWind = dayHours.maxOfOrNull { it.wind } ?: 0.0,
            avgHumidity = dayHours.map { it.humidity }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        )
    }
    if (days.size != 5 || hours.isEmpty()) throw IOException("Forecast response is missing daily or hourly values")
    return WeatherForecast(days, hours, response.optString("timezone", "UTC").ifBlank { "UTC" })
}

private fun sprayWindowMessage(
    hours: List<ForecastHour>,
    ar: Boolean,
    forecastDate: String? = null,
    timeZone: String = "Africa/Cairo"
): String {
    val localNow = java.time.ZonedDateTime.now(java.time.ZoneId.of(timeZone))
    val today = localNow.toLocalDate().toString()
    val targetDate = forecastDate ?: today
    val firstHour = if (targetDate == today) localNow.hour else 0
    val remaining = hours.filter { it.date == targetDate && it.hour >= firstHour }.sortedBy { it.hour }
    if (remaining.isEmpty()) {
        return if (ar) "لا تتوفر ساعات متبقية لليوم؛ راجع توقعات الغد." else "No remaining forecast hours today; check tomorrow's forecast."
    }

    val rainHours = remaining.filter { it.rainProbability >= 50.0 }
    val rainHour = rainHours.firstOrNull()
    val preferred = remaining.filter {
        (it.hour in 6..10 || it.hour in 16..18) &&
            it.rainProbability < 40.0 &&
            it.wind <= 15.0 &&
            it.temperature < 32.0
    }
    val dryingGapHours = 2
    val safe = preferred.filter { sprayHour ->
        rainHours.none { rain -> rain.hour >= sprayHour.hour && rain.hour < sprayHour.hour + dryingGapHours }
    }
    if (safe.isNotEmpty()) {
        val start = safe.first().hour
        var end = start
        safe.drop(1).takeWhile { it.hour == end + 1 }.forEach { end = it.hour }
        val window = "${digits("%02d:00".format(Locale.ENGLISH, start), ar)}–${digits("%02d:00".format(Locale.ENGLISH, end + 1), ar)}"
        val nextRain = rainHours.firstOrNull { it.hour >= start }
        return if (ar) {
            "أفضل وقت للرش اليوم: من $window" +
                if (nextRain != null) " قبل المطر المتوقع الساعة ${digits("%02d:00".format(Locale.ENGLISH, nextRain.hour), true)}." else " مع جو هادئ."
        } else {
            "Best spray window today: $window" +
                if (nextRain != null) " before expected rain at ${"%02d:00".format(Locale.ENGLISH, nextRain.hour)}." else " with calmer weather."
        }
    }

    if (rainHour != null) {
        return if (ar) {
            "اليوم غير مناسب للرش (متوقع مطر قد يغسل الرشة) — متوقع الساعة ${digits("%02d:00".format(Locale.ENGLISH, rainHour.hour), true)}."
        } else {
            "Spraying is not suitable today (rain may wash off the spray); expected at ${"%02d:00".format(Locale.ENGLISH, rainHour.hour)}."
        }
    }
    val highWind = remaining.firstOrNull { it.wind > 15.0 }
    if (highWind != null) {
        return if (ar) "أجّل الرش بسبب رياح متوقعة ${digits(highWind.wind.toInt().toString(), true)} كم/س الساعة ${digits("%02d:00".format(Locale.ENGLISH, highWind.hour), true)}."
        else "Delay spraying: wind may reach ${highWind.wind.toInt()} km/h at ${"%02d:00".format(Locale.ENGLISH, highWind.hour)}."
    }
    val hot = remaining.maxByOrNull { it.temperature }
    return if (ar) {
        if (hot != null && hot.temperature >= 32.0) "تجنّب الرش وقت الحر؛ الحرارة تصل ${digits(hot.temperature.toInt().toString(), true)}°م."
        else "لا توجد نافذة رش آمنة واضحة اليوم؛ راجع الملصق واستشر مهندساً زراعياً."
    } else {
        if (hot != null && hot.temperature >= 32.0) "Avoid spraying in peak heat; temperature reaches ${hot.temperature.toInt()}°C."
        else "No clearly safe spray window today; check the product label and consult an agronomist."
    }
}

private val mixMaterials = listOf(
    "sulfur" to ("كبريت ميكروني" to "Sulfur"),
    "oil" to ("زيت معدني" to "Mineral oil"),
    "copper" to ("نحاس (أوكسي كلورو / هيدروكسيد)" to "Copper fungicide"),
    "amino" to ("أحماض أمينية / سماد ورقي" to "Amino acids / Foliar"),
    "alkaline" to ("مبيد قلوي / صابون بوتاسي" to "Alkaline / Soap"),
    "acidic" to ("مبيد حامضي / حشري عضوي" to "Acidic / Organophosphate"),
    "calcium" to ("كالسيوم / نترات كالسيوم" to "Calcium nitrate"),
    "phosphorus" to ("فسفور / بوتاسيوم عالي" to "Phosphorus / High K")
)

private data class SeasonalCrop(
    val id: String,
    val season: String,
    val icon: String,
    val ar: String,
    val en: String,
    val days: Int,
    val tipAr: String,
    val tipEn: String
)

private val egyptSeasonalCrops = listOf(
    SeasonalCrop("radish", "winter", "\uD83E\uDED8", "فجل", "Radish", 30,
        "ري خفيف منتظم عشان الجذور ما تتشققش. الجمع خلال 25–35 يوم.",
        "Light regular watering to avoid cracking. Harvest in 25–35 days."),
    SeasonalCrop("arugula", "winter", "\uD83C\uDF3F", "جرجير", "Arugula", 35,
        "أول حش بعد 30–35 يوم ويتحش أكتر من مرة في الأرض الطينية المخدومة.",
        "First cut in 30–35 days; multiple cuts in fertile clay soil."),
    SeasonalCrop("herbs_w", "winter", "\uD83C\uDF3F", "كزبرة / شبت / بقدونس", "Coriander / Dill / Parsley", 40,
        "ورقيات سريعة بتجيب دورة كاش قريبة، راقب رطوبة السطح وقت الإنبات.",
        "Fast leafy cash crops; keep topsoil evenly moist during germination."),
    SeasonalCrop("spinach", "winter", "\uD83E\uDD6C", "سبانخ", "Spinach", 45,
        "ممتازة في الطمي والتربة الطينية؛ ري متوازن وتجنب تغريق الجذور.",
        "Thrives in clay/loam; balanced watering without waterlogging."),
    SeasonalCrop("turnip", "winter", "\uD83E\uDED8", "لفت", "Turnip", 50,
        "تسميد بوتاسي خفيف وري منتظم عشان يطلع حجم موحّد وطري.",
        "Light potassium feeding and steady watering for uniform roots."),
    SeasonalCrop("chard", "winter", "\uD83E\uDD6C", "سلق", "Swiss Chard", 50,
        "يتحمل البرودة ويتحش أكتر من مرة طول الشتاء.",
        "Cold-tolerant and supports repeated harvests across winter."),
    SeasonalCrop("cucumber_gh", "winter", "\uD83E\uDD52", "خيار صوب", "Greenhouse Cucumber", 55,
        "يحتاج تهوية كويسة لمنع البياض الدقيقي والزغبي ومتابعة الرطوبة.",
        "Needs good ventilation against powdery/downy mildew."),
    SeasonalCrop("squash_w", "winter", "\uD83E\uDD52", "كوسة شتوي / مغطاة", "Winter Squash", 60,
        "جمع مبكر وتغطية من الصقيع؛ راقب البياض الزغبي والذبابة البيضاء.",
        "Protect from frost; monitor downy mildew and whitefly."),
    SeasonalCrop("berseem", "winter", "\uD83C\uDF3E", "برسيم مصري", "Berseem Clover", 60,
        "أول حشة تقريباً بعد 55–65 يوم؛ مخصّب ممتاز للأرض الطينية قبل الموز.",
        "First cut ~55–65 days; enriches clay soil with nitrogen."),
    SeasonalCrop("lettuce", "winter", "\uD83E\uDD6C", "خس", "Lettuce", 65,
        "رطوبة خفيفة متوازنة وتجنب العطش أو التغريق؛ جمع 60–70 يوم.",
        "Even moisture without stress. Ready in 60–70 days."),
    SeasonalCrop("beans_w", "winter", "\uD83E\uDEDB", "فاصوليا خضراء (خريفي/شتوي)", "Green Beans", 70,
        "تجنب الصقيع وزيادة الأزوت؛ انتظم في الري وقت التزهير.",
        "Avoid frost and excess nitrogen; steady irrigation at flowering."),
    SeasonalCrop("peas", "winter", "\uD83E\uDEDB", "بسلة", "Peas", 75,
        "خدمة خفيفة وري منتظم وقت التزهير والعقد بدون إسراف أزوت.",
        "Moderate watering during flowering; avoid excess nitrogen."),
    SeasonalCrop("beetroot", "winter", "\uD83E\uDED8", "بنجر أحمر", "Beetroot", 75,
        "يتحمل الملوحة الخفيفة وبيعطي إنتاجية عالية في الطمي.",
        "Handles mild salinity and yields well in fertile loam."),
    SeasonalCrop("broccoli", "winter", "\uD83E\uDD66", "بروكلي", "Broccoli", 90,
        "عناية بالكالسيوم والبورون وتجنب دودة ورق القطن وقت الشتل.",
        "Watch calcium/boron and protect young transplants from worms."),
    SeasonalCrop("carrot", "winter", "\uD83E\uDD55", "جزر", "Carrot", 95,
        "خفف بعد الإنبات وروي بانتظام عشان الجذور تطلع مستقيمة وناعمة.",
        "Thin early and water evenly for smooth straight roots."),
    SeasonalCrop("cabbage", "winter", "\uD83E\uDD6C", "كرنب", "Cabbage", 95,
        "مراقبة المن ودودة الكرنب مع تسميد متوازن لتكوين رأس تقيلة.",
        "Monitor aphids and cabbage worms; balanced nutrition for tight heads."),
    SeasonalCrop("cauliflower", "winter", "\uD83E\uDD66", "قرنبيط", "Cauliflower", 95,
        "حماية الأقراص من تغيرات الحرارة وتوفير بوتاسيوم وبورون.",
        "Protect curds from temperature swings; ensure K and boron."),
    SeasonalCrop("tomato_w", "winter", "\uD83C\uDF45", "طماطم شتوي / عروة متأخرة", "Winter Tomato", 110,
        "حماية من الندوة المتأخرة والصقيع ومتابعة توتا أبسلوتا والمن.",
        "Guard against late blight, frost, and Tuta absoluta."),
    SeasonalCrop("potato_w", "winter", "\uD83E\uDD54", "بطاطس شتوي / نيلي", "Potato", 110,
        "تقاوي معتمدة وتفادي الرطوبة الزايدة عشان الندوة المتأخرة.",
        "Use certified seed tubers; avoid excess moisture for blight control."),
    SeasonalCrop("fava", "winter", "\uD83E\uDEDB", "فول بلدي / أخضر", "Fava Beans", 120,
        "يحب التربة الطينية وبيثبّت نيتروجين؛ راقب المن والتبقع الشوكولاتي.",
        "Great for clay soil; fixes nitrogen. Watch aphids and chocolate spot."),
    SeasonalCrop("strawberry", "winter", "\uD83C\uDF53", "فراولة", "Strawberry", 120,
        "موسم مستمر؛ يحتاج صرف ممتاز ومتابعة العفن الرمادي والعنكبوت.",
        "Needs good drainage; watch gray mold and spider mites."),
    SeasonalCrop("barley", "winter", "\uD83C\uDF3E", "شعير", "Barley", 140,
        "منخفض التكلفة ويتحمل الجفاف والملوحة النسبية.",
        "Low input cost; tolerates drought and moderate salinity."),
    SeasonalCrop("onion_w", "winter", "\uD83E\uDDC5", "بصل شتوي", "Winter Onion", 150,
        "قابل للتخزين — راقب البياض الزغبي والتربس وأوقف الري قبل الجمع.",
        "Storable crop; watch downy mildew/thrips and stop water pre-harvest."),
    SeasonalCrop("spices_w", "winter", "\uD83C\uDF3E", "كمون / كراوية / ينسون", "Cumin / Caraway / Anise", 150,
        "تكلفة ري قليلة ومحصول تصديري قابل للتخزين.",
        "Low water requirement; storable spice/export crop."),
    SeasonalCrop("artichoke", "winter", "\uD83C\uDF3F", "خرشوف", "Artichoke", 150,
        "مناسب للتصدير والطمي الخصب وبيحتاج تصريف جيد.",
        "Strong export potential in well-drained fertile soils."),
    SeasonalCrop("wheat", "winter", "\uD83C\uDF3E", "قمح", "Wheat", 160,
        "محصول استراتيجي مستقر؛ ريات منظمة وقت طرد السنابل وامتلاء الحبة.",
        "Stable staple; ensure water at heading and grain-fill."),
    SeasonalCrop("garlic", "winter", "\uD83E\uDDC4", "ثوم", "Garlic", 180,
        "قابل للتخزين والتصدير؛ تفادي تغريق التربة ومراقبة الصدأ.",
        "Storable/export crop; prevent waterlogging and monitor rust."),
    SeasonalCrop("sugar_beet", "winter", "\uD83E\uDED8", "بنجر سكر", "Sugar Beet", 185,
        "تعاقد مصانع وعائد مستقر في الأراضي الطينية.",
        "Contracted factory crop with stable returns in clay soil."),
    SeasonalCrop("greens_s", "summer", "\uD83C\uDF3F", "جرجير / فجل صيفي", "Summer Greens", 30,
        "ري صباحي مبكر أو عصاري لتقليل الحر وتجنب الإزهار السريع.",
        "Water early/late to beat heat and slow bolting."),
    SeasonalCrop("molokhia", "summer", "\uD83C\uDF3F", "ملوخية", "Molokhia", 45,
        "سريعة جداً في الصيف وتتحش كذا مرة؛ تجنب العطش الشديد.",
        "Very fast summer crop with repeat cuts; avoid severe drought."),
    SeasonalCrop("cucumber_s", "summer", "\uD83E\uDD52", "خيار مكشوف صيفي", "Summer Cucumber", 50,
        "راقب الذبابة البيضاء والعنكبوت الأحمر والحر الشديد وقت العقد.",
        "Monitor whitefly, spider mites, and heat stress during fruit set."),
    SeasonalCrop("squash_s", "summer", "\uD83E\uDD52", "كوسة صيفي", "Summer Squash", 50,
        "حساسية عالية لفيروس تجعد الأوراق؛ مكافحة مبكرة للذبابة البيضاء.",
        "High virus sensitivity; control whitefly early."),
    SeasonalCrop("faqous", "summer", "\uD83E\uDD52", "قثاء / فاقوس", "Snake Melon (Faqous)", 50,
        "إقبال صيفي ممتاز في مصر ومصاريفه خفيفة نسبياً.",
        "High local summer demand with relatively low costs."),
    SeasonalCrop("mint_s", "summer", "\uD83C\uDF3F", "نعناع / ريحان", "Mint / Basil", 50,
        "أول حشة خلال ~50 يوم ومستمر طول الموسم؛ راقب العنكبوت والتربس.",
        "First cut ~50 days, continuous harvest; watch mites and thrips."),
    SeasonalCrop("okra", "summer", "\uD83E\uDEDB", "بامية", "Okra", 60,
        "تبدأ الجمع بعد ~60 يوم وتستمر طول الصيف؛ بتتحمل الحرارة العالية.",
        "Starts yielding ~60 days and continues all summer; heat-tolerant."),
    SeasonalCrop("beans_s", "summer", "\uD83E\uDEDB", "فاصوليا صيفي", "Summer Green Beans", 65,
        "حافظ على ري منتظم وقت التزهير لتفادي تنفيل النوار.",
        "Steady irrigation during flowering prevents blossom drop."),
    SeasonalCrop("cowpea", "summer", "\uD83E\uDEDB", "لوبيا", "Cowpea", 75,
        "يتحمل الحر وأقل تكلفة من محاصيل كتير؛ قابل للتخزين جاف.",
        "Heat-tolerant, modest input cost, storable when dried."),
    SeasonalCrop("eggplant", "summer", "\uD83C\uDF46", "باذنجان", "Eggplant", 75,
        "مراقبة الحفار والعنكبوت الأحمر ودودة الثمار؛ إنتاج طويل.",
        "Watch red mites and fruit borers; long harvest window."),
    SeasonalCrop("pepper", "summer", "\uD83E\uDED1", "فلفل رومي / حامي", "Pepper", 75,
        "توازن كالسيوم وبوتاسيوم ومكافحة التربس والذبابة البيضاء.",
        "Balance Ca/K and manage thrips and whitefly."),
    SeasonalCrop("melon", "summer", "\uD83C\uDF48", "كنتالوب / شمام", "Cantaloupe / Melon", 80,
        "تفادي التغريق وقت النضج عشان السكر والجودة ما تقلش.",
        "Reduce irrigation near ripening to maximize sweetness."),
    SeasonalCrop("watermelon", "summer", "\uD83C\uDF49", "بطيخ", "Watermelon", 90,
        "تنظيم الري والتسميد البوتاسي مهم جداً لمنع التشقق وضمان الحلاوة.",
        "Controlled irrigation and potassium prevent cracking."),
    SeasonalCrop("sunflower", "summer", "\uD83C\uDF3B", "دوار الشمس", "Sunflower", 95,
        "سوق زيوت ومقرمشات؛ يتحمل ظروف صيفية مختلفة.",
        "Oil/seed crop that handles diverse summer conditions."),
    SeasonalCrop("sesame", "summer", "\uD83C\uDF3E", "سمسم", "Sesame", 100,
        "طلب تصديري ومحلي عالي مع استهلاك ماء متوسط ومصاريف معقولة.",
        "Strong local/export demand with moderate water needs."),
    SeasonalCrop("tomato_s", "summer", "\uD83C\uDF45", "طماطم صيفي", "Summer Tomato", 100,
        "مكافحة توتا أبسلوتا والذبابة وحماية الثمار من لفحة الشمس.",
        "Manage Tuta absoluta, whitefly, and sunscald."),
    SeasonalCrop("soybean", "summer", "\uD83E\uDEDB", "فول صويا", "Soybean", 105,
        "تحسين التربة وتوفير علف وبروتين؛ راقب دودة ورق القطن.",
        "Improves soil; watch cotton leafworm."),
    SeasonalCrop("sorghum", "summer", "\uD83C\uDF3E", "ذرة رفيعة", "Sorghum", 105,
        "تتحمل الحرارة العالية ونقص الماء أكتر من الذرة الشامية.",
        "More heat- and drought-tolerant than maize."),
    SeasonalCrop("maize", "summer", "\uD83C\uDF3D", "ذرة شامية", "Maize (Corn)", 110,
        "حساسية عالية للعطش وقت التزهير؛ راقب دودة الحشد الخريفية.",
        "Sensitive to water stress at tasseling; watch fall armyworm."),
    SeasonalCrop("peanut", "summer", "\uD83E\uDD5C", "فول سوداني", "Peanut", 120,
        "أفضل في الأراضي الخفيفة والرملية (أضعف في الطين الثقيل).",
        "Prefers light sandy soil; less suited to heavy clay."),
    SeasonalCrop("sweet_potato", "summer", "\uD83C\uDF60", "بطاطا حلوة", "Sweet Potato", 120,
        "إنتاجية وتصدير قويين وبتتخزن؛ احرص على صرف كويس.",
        "High yield and export potential; ensure good drainage."),
    SeasonalCrop("rice", "summer", "\uD83C\uDF3E", "أرز", "Rice", 125,
        "خاضع لمساحات الزراعة المسموح بها من وزارة الري والموارد المائية.",
        "Subject to authorized rice-zone quotas by irrigation authorities."),
    SeasonalCrop("cotton", "summer", "\uD83C\uDF3E", "قطن", "Cotton", 170,
        "موسم طويل؛ مراقبة دودة اللوز والمن ومتابعة تسعير التعاقد.",
        "Long season; watch bollworms/aphids and contract pricing."),
    SeasonalCrop("taro", "summer", "\uD83E\uDD54", "قلقاس", "Taro", 210,
        "مناسب للأرض الطينية ومياه النيل؛ يحتاج ري وفير وموسم طويل.",
        "Suited to clay soil and Nile water; long wet-season crop.")
)

private data class BananaWeek(val week: Int, val arTitle: String, val enTitle: String, val arDesc: String, val enDesc: String)

private val bananaPlantingWeeks = listOf(
    BananaWeek(1, "تنظيف وتجهيز الأرض", "Clear & level land",
        "إزالة بقايا المحصول الشتوي (جزر/بسلة/جرجير) وحرث الأرض وتنعيمها.",
        "Clear winter crop residue, plow, and level the plot."),
    BananaWeek(2, "الحرث العميق والتشميس", "Deep plowing & solarizing",
        "حرث تحت التربة وتشميس الأرض عدة أيام لتهوية التربة الطينية.",
        "Subsoil plow and let soil aerate in the sun."),
    BananaWeek(3, "الخدمة العضوية والفوسفات", "Organic manure & P",
        "نثر سماد عضوي متحلل + سوبر فوسفات وكبريت زراعي وتقليبهم في الأرض.",
        "Apply well-rotted compost, superphosphate, and sulfur."),
    BananaWeek(4, "تخطيط الجور وشبكة الري", "Mark holes & irrigation",
        "تحديد مسافات الزراعة وتجهيز خطوط الري وتطهيرها قبل الغرس.",
        "Mark planting spacing and prepare/flush irrigation lines."),
    BananaWeek(5, "حفر الجور وخلط التربة", "Dig & prep holes",
        "حفر الجور وتجهيز خلطة ردم غنية ونظيفة قبل وصول الشتلات.",
        "Dig planting holes and mix clean enriched backfill."),
    BananaWeek(6, "حجز واختيار الشتلات", "Select healthy plants",
        "اختيار شتلات أنسجة أو خلفات خالية من الأمراض والفيروسات.",
        "Source certified tissue-culture plants or clean suckers."),
    BananaWeek(7, "أسبوع الغرس (مارس)", "Planting week (March)",
        "الزراعة في جو معتدل، ضغط خفيف حول الجذر، وريّـة غسيل/تثبيت فورية.",
        "Plant in mild weather, firm gently, and water immediately."),
    BananaWeek(8, "الرعاية الأولية والترقيع", "Early care & gap-fill",
        "متابعة الإنبات بعد الغرس، الترقيع لو في غيبة، وري خفيف منتظم.",
        "Monitor sprouting, replace gaps, and maintain light watering.")
)

private fun harvestMonthFrom(startMonth: Int, days: Int): Int {
    val monthsAhead = (days / 30.0).roundToInt().coerceAtLeast(1)
    return ((startMonth - 1 + monthsAhead) % 12) + 1
}

private fun makeSeasonalCropPlan(
    crop: SeasonalCrop,
    ar: Boolean,
    startMonth: Int,
    spacing: CropSpacing?
): JSONObject {
    val harvestMonth = harvestMonthFrom(startMonth, crop.days)
    val harvestRange = "${(crop.days - 5).coerceAtLeast(1)}–${crop.days + 5}"
    val plan = JSONArray()
    fun addTask(month: Int, titleAr: String, titleEn: String, reasonAr: String, reasonEn: String) {
        plan.put(
            JSONObject()
                .put("month", month)
                .put("ar", titleAr)
                .put("en", titleEn)
                .put("whyAr", reasonAr)
                .put("whyEn", reasonEn)
                .put("activeIngredient", "")
                .put("priority", "essential")
                .put("irrigation", "")
                .put("matureOnly", false)
                .put("expectedAr", "")
                .put("expectedEn", "")
        )
    }
    addTask(
        startMonth,
        "تجهيز الأرض والزراعة — ${crop.ar}",
        "Prepare soil and plant — ${crop.en}",
        "سوِّ الأرض الطينية وحسّن الصرف، واستخدم تقاوي/شتلات معتمدة. عمق الزراعة والمسافات تختلف حسب الصنف؛ اتبع بطاقة التقاوي أو توصية الإرشاد الزراعي المحلي.",
        "Level clay soil and improve drainage; use certified seed or transplants. Planting depth and spacing vary by cultivar; follow the seed label or local extension guidance."
    )
    addTask(
        ((startMonth) % 12) + 1,
        "متابعة الري والتغذية",
        "Irrigation and nutrition follow-up",
        "اعمل رية تأسيس بعد الزراعة، ثم افحص رطوبة التربة يومياً واضبط الري حسب الجو ومرحلة النمو. في الأرض الطينية تجنب التغريق؛ اعتمد التسميد على تحليل التربة وملصق السماد.",
        "Water after planting, then check soil moisture daily and adjust by weather and growth stage. Avoid waterlogging in clay; base fertilizer on a soil test and its label."
    )
    addTask(
        harvestMonth,
        "فحص الآفات وتجهيز الحصاد",
        "Scout pests and prepare for harvest",
        "افحص الأوراق والنموات أسبوعياً وسجل أي أعراض قبل اختيار المكافحة. موعد الجمع التقريبي ${harvestRange} يوم من تاريخ الزراعة؛ افحص نضج المحصول ميدانياً.",
        "Inspect leaves and new growth weekly and record symptoms before choosing control. Approximate harvest is ${harvestRange} days after planting; confirm maturity in the field."
    )
    val planAr = "التأسيس والزراعة: تجهيز التربة الطينية وتحسين الصرف، ثم استخدام تقاوي أو شتلات معتمدة. عمق الزراعة والمسافات حسب الصنف وبطاقة التقاوي.\\n" +
        "الري: رية تأسيس بعد الزراعة، ثم فحص رطوبة التربة يومياً وريّ متوازن دون تغريق؛ زِد المتابعة في الحر.\\n" +
        "المتابعة والتسميد: فحص أسبوعي للآفات والأعراض، وتسميد حسب تحليل التربة وملصق السماد؛ لا تستخدم مبيداً وقائياً أو جرعة غير موصى بها.\\n" +
        "الجمع المتوقع: بعد ${harvestRange} يوم تقريباً (حول الشهر $harvestMonth)، مع تأكيد النضج ميدانياً. ملاحظة المحصول: ${crop.tipAr}"
    val planEn = "Establishment: prepare clay soil and improve drainage; use certified seed/transplants. Use cultivar-specific planting depth and spacing from the seed label.\\n" +
        "Irrigation: water after planting, then check soil moisture daily and irrigate evenly without waterlogging; increase monitoring in hot weather.\\n" +
        "Follow-up and fertilizer: scout for pests and symptoms weekly; fertilize according to a soil test and fertilizer label. Do not apply unverified preventive pesticide rates.\\n" +
        "Expected harvest: about ${harvestRange} days (around month $harvestMonth); confirm maturity in the field. Crop note: ${crop.tipEn}"
    return JSONObject()
        .put("id", "seasonal_${crop.id}")
        .put("ar", crop.ar)
        .put("en", crop.en)
        .put("icon", crop.icon)
        .put("isCustom", true)
        .put("isSeasonalPlan", true)
        .put("seasonalPlanAr", planAr)
        .put("seasonalPlanEn", planEn)
        .put("spacingAr", spacing?.ar.orEmpty())
        .put("spacingEn", spacing?.en.orEmpty())
        .put("spacingCaveatAr", spacing?.caveatAr.orEmpty())
        .put("spacingSourceTitle", spacing?.sourceTitle.orEmpty())
        .put("spacingSourceUrl", spacing?.sourceUrl.orEmpty())
        .put("planUpdatedAt", System.currentTimeMillis())
        .put("varieties", JSONArray())
        .put("plan", plan)
        .put("extras", JSONArray())
}

private fun daysUntilNextMarch(): Int {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply {
        set(Calendar.MONTH, Calendar.MARCH)
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now.timeInMillis) add(Calendar.YEAR, 1)
    }
    return TimeUnit.MILLISECONDS.toDays(target.timeInMillis - now.timeInMillis).toInt().coerceAtLeast(1)
}

private fun cropStage(elapsed: Int, total: Int, ar: Boolean): String {
    val ratio = elapsed.toFloat() / total.coerceAtLeast(1).toFloat()
    return when {
        ratio >= 1f -> if (ar) "مرحلة الحصاد والجمع" else "Harvest ready"
        ratio >= 0.80f -> if (ar) "مرحلة النضج" else "Ripening"
        ratio >= 0.55f -> if (ar) "التزهير / العقد وتكوين الثمار" else "Flowering / Fruit set"
        ratio >= 0.20f -> if (ar) "النمو الخضري" else "Vegetative growth"
        else -> if (ar) "الإنبات والتأسيس" else "Germination & establishment"
    }
}

private fun typicalFruitingYears(cropId: String, ar: Boolean): String = when (cropId) {
    "orange", "mandarin" -> if (ar) "تبدأ الإثمار الاقتصادي غالباً بعد 3–4 سنوات من الغرس (بشائر خفيفة بعد 2.5–3 سنوات)." else "Usually bears in 3–4 years."
    "mango" -> if (ar) "الأصناف المطعومة/الأجنبية تثمر غالباً بعد 3–4 سنوات، والبلدي قد يأخذ 5–7 سنوات." else "Grafted: 3–4 years; local: 5–7 years."
    "banana" -> if (ar) "شتلات الأنسجة بتطلع أول سباطة غالباً بعد 10–14 شهر من الغرس." else "First bunch typically in 10–14 months."
    else -> if (ar) "تعتمد المدة على نوع المحصول والصنف (أشجار مطعومة غالباً 3–4 سنوات، محاصيل موسمية 2–6 شهور)." else "Depends on crop and variety."
}

private fun fertilizerRecommendation(yearsAgo: Int, month: Int, ar: Boolean): String {
    return when {
        yearsAgo >= 2 -> if (ar)
            "الأرض بقالها $yearsAgo سنة بدون تسميد أرضي كافٍ! يُنصح بـ: سماد عضوي متحلل + سوبر فوسفات + سلفات بوتاسيوم + كبريت زراعي في الخدمة الشتوية (ديسمبر–فبراير)، ثم دفعات أزوت متوازنة وبوتاسيوم مع التزهير والتحجيم."
        else "Due for full organic manure + superphosphate + potassium sulfate + sulfur this winter, then balanced NPK."
        yearsAgo == 1 -> if (ar)
            "مضت سنة على آخر تسميد — ممتاز تكمّل برنامج العناصر: ${if (month in listOf(12, 1, 2)) "خدمة شتوية خفيفة (كمبوست + سوبر فوسفات)." else if (month in 3..5) "نيتروجين متوازن + زنك وبورون وحديد ورقي." else "سلفات بوتاسيوم + نترات كالسيوم للتحجيم وتقوية القشرة."}"
        else "1 year since last manure — follow seasonal NPK and micronutrients."
        else -> if (ar)
            "التسميد الأرضي حديث (أقل من سنة) ✅. ركّز الشهر ده على التغذية الدورية بالري فقط: ${if (month in 3..5) "دفعات أزوت + عناصر صغرى (حديد/زنك/منجنيز)." else if (month in 6..9) "بوتاسيوم وكالسيوم للتحجيم." else "تسميد خفيف جداً أو راحة شتوية."}"
        else "Recently fertilized — maintain light seasonal fertigation only."
    }
}

private fun checkMix(a: String, b: String, ar: Boolean): Triple<String, String, Color> {
    if (a == b) return Triple(
        if (ar) "نفس المادة" else "Same material",
        if (ar) "اختر مادتين مختلفتين عشان نفحص توافق الخلط." else "Select two different materials to check compatibility.",
        Color(0xFF6B7280)
    )
    val pair = setOf(a, b)
    return when {
        pair == setOf("sulfur", "oil") -> Triple(
            if (ar) "\uD83D\uDEAB ممنوع الخلط نهائياً" else "\uD83D\uDEAB Do NOT mix",
            if (ar) "قد يسبب الجمع بين الكبريت والزيوت ضرراً للنبات. لا تخلطهما؛ اتبع فاصل الرش المكتوب على الملصق أو اسأل مهندساً زراعياً."
            else "Sulfur and oils can injure plants when used too close together. Do not tank-mix; follow the product-label interval or ask an agronomist.",
            Color(0xFFC93B3B)
        )
        pair == setOf("copper", "amino") -> Triple(
            if (ar) "\uD83D\uDEAB ممنوع الخلط" else "\uD83D\uDEAB Do NOT mix",
            if (ar) "النحاس مع الأحماض الأمينية ممكن يحرر نحاس حر ويحرق الأوراق الحديثة أو يبطل مفعول الخلطة."
            else "Copper with amino acids can release free copper and cause phytotoxicity.",
            Color(0xFFC93B3B)
        )
        pair == setOf("alkaline", "acidic") -> Triple(
            if (ar) "\uD83D\uDEAB ممنوع الخلط" else "\uD83D\uDEAB Do NOT mix",
            if (ar) "مادة قلوية مع مادة حامضية بيعادلوا بعض وتكسر المادة الفعالة وتروح عليك الرشة."
            else "Alkaline and acidic products neutralize each other and break down the active ingredient.",
            Color(0xFFC93B3B)
        )
        pair == setOf("calcium", "phosphorus") || pair == setOf("calcium", "sulfur") -> Triple(
            if (ar) "\uD83D\uDEAB ممنوع الخلط (بيرسّب)" else "\uD83D\uDEAB Do NOT mix (precipitates)",
            if (ar) "الكالسيوم مع الفسفور أو الكبريت بيعمل ترسيب جامد في الخزان ويسد الفونيات."
            else "Calcium precipitates with phosphorus or sulfur and clogs sprayer nozzles.",
            Color(0xFFC93B3B)
        )
        pair == setOf("copper", "oil") -> Triple(
            if (ar) "\u26a0\ufe0f لا يمكن تأكيد التوافق" else "\u26a0\ufe0f Compatibility unverified",
            if (ar) "تركيبة المنتج والمحصول والحرارة تغيّر مستوى الخطر. لا تخلط إلا إذا سمح ملصقا المنتجين بذلك صراحة."
            else "Formulation, crop, and temperature affect risk. Mix only when both product labels explicitly allow it.",
            Color(0xFFD97706)
        )
        else -> Triple(
            if (ar) "\u26a0\ufe0f التوافق غير مؤكد" else "\u26a0\ufe0f Compatibility unverified",
            if (ar) "فئات المواد وحدها لا تكفي لتأكيد التوافق. لا تخلط إلا إذا أجاز ملصق المنتجين ذلك؛ اختبار البرطمان لا يثبت أمان الرش على النبات."
            else "Material categories alone cannot confirm compatibility. Mix only if both product labels allow it; a jar test does not prove crop safety.",
            Color(0xFFD97706)
        )
    }
}

private fun entryYear(e: JSONObject): Int {
    val ts = e.optLong("ts", 0L)
    if (ts <= 0L) return Calendar.getInstance().get(Calendar.YEAR)
    val cal = Calendar.getInstance()
    cal.timeInMillis = ts
    return cal.get(Calendar.YEAR)
}

private fun entryMonth(e: JSONObject): Int {
    val ts = e.optLong("ts", 0L)
    if (ts <= 0L) return Calendar.getInstance().get(Calendar.MONTH) + 1
    val cal = Calendar.getInstance()
    cal.timeInMillis = ts
    return cal.get(Calendar.MONTH) + 1
}

private fun formatEntryDate(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH).format(Date(ts))
}

private val AgroDarkColors = darkColorScheme(
    primary = Color(0xFF5AF0A2),
    onPrimary = Color(0xFF042516),
    secondary = Color(0xFF80FFB5),
    background = Color(0xFF08110C),
    onBackground = Color(0xFFF2FFF6),
    surface = Color(0xFF101C15),
    onSurface = Color(0xFFF2FFF6),
    surfaceVariant = Color(0xFF1A2A20),
    onSurfaceVariant = Color(0xFFC0D2C6),
    error = Color(0xFFF87171),
    outline = Color(0xFF526B5B)
)

private val AgroLightColors = lightColorScheme(
    primary = Color(0xFF075B32),
    onPrimary = Color.White,
    secondary = Color(0xFF087A3D),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF101810),
    surface = Color.White,
    onSurface = Color(0xFF101810),
    surfaceVariant = Color(0xFFF1F5F1),
    onSurfaceVariant = Color(0xFF293A30),
    error = Color(0xFFB3261E),
    outline = Color(0xFF65766B)
)

class MainActivity : ComponentActivity() {
    private var today by mutableStateOf(Calendar.getInstance())
    private var notifGranted by mutableStateOf(true)
    private var incomingNotificationIntent by mutableStateOf<Intent?>(null)
    private var notificationVersion by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        today = Calendar.getInstance()
        notificationVersion++
        notifGranted = if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        cleanupOldScanLogs()
    }

    @Deprecated("Deprecated in Android 13; retained for the existing notification permission flow")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            testFollowUpNow(this)
        }
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingNotificationIntent = intent
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        incomingNotificationIntent = intent
        notifGranted = if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        PlotStore.initialize(this)
        initializePerAppLocale()
        cleanupOldScanLogs()
        prefs().edit().remove("ai_key_github").remove("ai_github_model").apply()
        schedulePlanReview(this)
        scheduleWeatherAlerts(this)
        schedulePhotoHistoryCleanup(this)
        scheduleDirectDrivePeriodicSync(this)
        val baseCrops = JSONArray(assets.open("plans.json").bufferedReader().use { it.readText() })
            .objects()
            .map { CropPlanLibrary.attachSpacing(this, it) }
        PlotStore.migrateLegacyCatalog(this, baseCrops)
        setContent {
            val repository = remember { uiSettingsRepository() }
            var uiSettings by remember { mutableStateOf(repository.load()) }
            val scheme = if (uiSettings.themeMode.isDark(isSystemInDarkTheme())) {
                AgroDarkColors
            } else {
                AgroLightColors
            }

            CompositionLocalProvider(LocalUiSettings provides uiSettings) {
                MaterialTheme(
                    colorScheme = scheme,
                    shapes = experienceShapes(uiSettings.experienceMode)
                ) {
                    CompositionLocalProvider(
                        androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = FontFamily(Font(R.font.readex_pro_regular))
                        )
                    ) {
                        App(
                            uiSettings = uiSettings,
                            onUiSettingsChange = { updated ->
                                val oldPowerSaver = uiSettings.powerSaver
                                uiSettings = repository.save(updated)
                                if (oldPowerSaver != updated.powerSaver) {
                                    refreshPowerAwareSchedules(this@MainActivity)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    private fun initializePerAppLocale() {
        if (Build.VERSION.SDK_INT < 33) return
        val manager = getSystemService(LocaleManager::class.java)
        if (manager.applicationLocales.isEmpty) {
            manager.applicationLocales = LocaleList.forLanguageTags(lang())
        }
    }

    private fun tr(ar: String, en: String) = if (lang() == "ar") ar else en
    private fun save(k: String, v: String) = prefs().edit().putString(k, v).apply()

    // --- Custom crops stored in SharedPreferences ---
    private fun loadCustomCrops(): List<JSONObject> {
        return try { JSONArray(prefs().getString("custom_crops_v1", "[]") ?: "[]").objects() } catch (_: Exception) { emptyList() }
    }

    private fun saveCustomCrop(cropObj: JSONObject) {
        val arr = try { JSONArray(prefs().getString("custom_crops_v1", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        arr.put(cropObj)
        save("custom_crops_v1", arr.toString())
    }

    private fun cropPlan(crop: JSONObject): List<JSONObject> {
        val id = crop.optString("id")
        val override = prefs().getString("crop_plan_override_$id", null)
        if (!override.isNullOrBlank()) return JSONArray(override).objects().map(TreatmentPlanSafety::sanitizeUnreviewedEntry)
        val entries = crop.optJSONArray("plan")?.objects().orEmpty()
        if (crop.optBoolean("isCustom", false)) {
            if (entries.any { it.optBoolean("treatmentUnverified", false) }) {
                return entries.map(TreatmentPlanSafety::sanitizeUnreviewedEntry)
            }
            val libraryItem = (CropPlanLibrary.search(this, crop.optString("ar")) +
                CropPlanLibrary.search(this, crop.optString("en")))
                .distinctBy { it.id }
                .firstOrNull()
                ?: return entries
            return CropPlanLibrary.buildCrop(this, libraryItem, id)
                .getJSONArray("plan").objects()
        }
        return entries.map(TreatmentPlanSafety::sanitizeUnreviewedEntry)
    }

    private fun cropPlantingSteps(crop: JSONObject): List<JSONObject> {
        val id = crop.optString("id")
        val override = prefs().getString("crop_planting_steps_$id", null)
        val stored = if (override.isNullOrBlank()) crop.optJSONArray("plantingSteps")?.objects().orEmpty()
        else JSONArray(override).objects()
        if (stored.isNotEmpty()) return stored
        val fallback = CropPlanLibrary.buildManualCrop(this, crop.optString("ar"), crop.optString("icon", "🌱"), id)
        return fallback.getJSONArray("plantingSteps").objects()
    }

    private fun saveCropPlan(cropId: String, entries: List<JSONObject>) {
        prefs().edit().putString(
            "crop_plan_override_$cropId",
            JSONArray().apply { entries.forEach { put(JSONObject(it.toString())) } }.toString()
        ).apply()
    }

    private fun saveCropPlantingSteps(cropId: String, steps: List<JSONObject>) {
        prefs().edit().putString(
            "crop_planting_steps_$cropId",
            JSONArray().apply { steps.forEach { put(JSONObject(it.toString())) } }.toString()
        ).apply()
    }

    private fun deleteCustomCrop(id: String) {
        val arr = try { JSONArray(prefs().getString("custom_crops_v1", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val newArr = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("id") != id) newArr.put(o)
        }
        save("custom_crops_v1", newArr.toString())
    }

    // --- Auto-expiring 7-day AI photo scan logs ---
    private fun scanDir(): File = File(
        filesDir,
        "ai_scan_logs/${PlotStore.activePlotId(this) ?: "unassigned"}"
    ).apply { if (!exists() && !mkdirs()) throw IOException("Could not create plot scan directory") }

    private fun loadScanLogs(): JSONArray {
        return try { PhotoHistory.load(this) } catch (_: Exception) { JSONArray() }
    }

    private fun cleanupOldScanLogs() {
        try {
            val result = PhotoHistory.expireOldPhotos(this)
            if (result.failures > 0) {
                prefs().edit().putString("photo_history_cleanup_error", "${result.failures} photo(s) could not be deleted").apply()
            } else {
                prefs().edit().remove("photo_history_cleanup_error").apply()
            }
        } catch (e: Exception) {
            prefs().edit()
                .putString("photo_history_cleanup_error", e.localizedMessage ?: e.javaClass.simpleName)
                .apply()
        }
    }

    private fun addScanLog(modeLbl: String, note: String, answer: String, provider: String, thumb: Bitmap?) {
        cleanupOldScanLogs()
        var path = ""
        if (thumb != null) {
            try {
                val f = File(scanDir(), "scan_${System.currentTimeMillis()}.jpg")
                val maxD = 1024
                val scale = if (thumb.width > maxD || thumb.height > maxD) maxD.toFloat() / maxOf(thumb.width, thumb.height).toFloat() else 1f
                val scaled = if (scale < 1f) Bitmap.createScaledBitmap(thumb, (thumb.width * scale).toInt().coerceAtLeast(1), (thumb.height * scale).toInt().coerceAtLeast(1), true) else thumb
                FileOutputStream(f).use { scaled.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                path = f.absolutePath
            } catch (_: Exception) {}
        }
        val arr = loadScanLogs()
        arr.put(
            JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("plotId", PlotStore.activePlotId(this).orEmpty())
                .put("mode", modeLbl)
                .put("note", note)
                .put("answer", answer.take(400))
                .put("provider", provider)
                .put("photoPath", path)
                .put("ts", System.currentTimeMillis())
        )
        PhotoHistory.save(this, arr)
    }

    // --- Ledger ---
    private fun loadLedger(): JSONArray {
        return try { JSONArray(prefs().getString("ledger_v1", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    }

    private fun saveLedger(arr: JSONArray) = save("ledger_v1", arr.toString())

    private fun compactLedgerSummary(): String {
        val list = loadLedger().objects()
        if (list.isEmpty()) return ""
        val byCrop = mutableMapOf<String, Pair<Double, Double>>()
        list.forEach { o ->
            val crop = o.optString("crop", "general")
            val amt = o.optDouble("amount", 0.0)
            val prev = byCrop[crop] ?: (0.0 to 0.0)
            byCrop[crop] = if (o.optString("type") == "expense") (prev.first + amt) to prev.second
            else prev.first to (prev.second + amt)
        }
        return byCrop.entries.take(5).joinToString(" | ") { (k, v) ->
            "$k: exp=${v.first.toInt()}, rev=${v.second.toInt()}"
        }
    }

    private fun buildFarmReportText(crops: List<JSONObject>): String {
        val entries = loadLedger().objects().sortedByDescending { it.optLong("ts") }
        val expenses = entries.filter { it.optString("type") == "expense" }.sumOf { it.optDouble("amount") }
        val income = entries.filter { it.optString("type") == "income" }.sumOf { it.optDouble("amount") }
        val ar = lang() == "ar"
        return buildString {
            appendLine(if (ar) "تقرير AgroPlan للمزرعة" else "AgroPlan farm report")
            appendLine(if (ar) "تاريخ التقرير: ${AgroBrain.formatTime(System.currentTimeMillis())}" else "Report date: ${AgroBrain.formatTime(System.currentTimeMillis())}")
            val reportLocation = farmLocationOrLegacy().name
            appendLine(if (ar) "الموقع: $reportLocation" else "Location: $reportLocation")
            appendLine()
            appendLine(if (ar) "المحاصيل والأشجار المسجلة (${crops.size})" else "Registered crops and trees (${crops.size})")
            crops.forEach { crop -> appendLine("• ${crop.optString(if (ar) "ar" else "en")}") }
            appendLine()
            appendLine(if (ar) "الملخص المالي" else "Financial summary")
            appendLine(if (ar) "المصروفات: ${fmt(expenses, ar, 2)} ج.م" else "Expenses: ${fmt(expenses, ar, 2)} EGP")
            appendLine(if (ar) "الإيرادات: ${fmt(income, ar, 2)} ج.م" else "Income: ${fmt(income, ar, 2)} EGP")
            appendLine(if (ar) "الصافي: ${fmt(income - expenses, ar, 2)} ج.م" else "Net: ${fmt(income - expenses, ar, 2)} EGP")
            appendLine()
            appendLine(if (ar) "عمليات السجل (${entries.size})" else "Ledger entries (${entries.size})")
            entries.forEach { entry ->
                val kind = if (entry.optString("type") == "expense") {
                    if (ar) "مصروف" else "Expense"
                } else if (ar) "إيراد" else "Income"
                appendLine(
                    "• ${AgroBrain.formatTime(entry.optLong("ts"))} | $kind | ${entry.optString("crop")} | " +
                        "${entry.optString("title")} | ${fmt(entry.optDouble("amount"), ar, 2)}"
                )
            }
            appendLine()
            val phiRecords = prefs().all.filterKeys { it.startsWith("phi_start_") }
            appendLine(if (ar) "متابعة فترة الأمان قبل الحصاد (PHI)" else "Pre-harvest interval (PHI) tracking")
            if (phiRecords.isEmpty()) {
                appendLine(if (ar) "لا توجد فترات أمان مسجلة." else "No PHI records saved.")
            } else {
                phiRecords.forEach { (key, rawStart) ->
                    val start = rawStart as? Long ?: 0L
                    val suffix = key.removePrefix("phi_start_")
                    val taskId = suffix.substringAfter('_', "")
                    val days = (prefs().getString("phi_days_$taskId", "14") ?: "14").num().toLong().coerceAtLeast(0L)
                    val safeAt = start + TimeUnit.DAYS.toMillis(days)
                    val remaining = TimeUnit.MILLISECONDS.toDays((safeAt - System.currentTimeMillis()).coerceAtLeast(0L))
                    appendLine(
                        "• ${taskId.replace('_', ' ')} | " +
                            if (remaining == 0L) {
                                if (ar) "اكتملت الفترة — راجع ملصق المنتج" else "Interval elapsed — verify product label"
                            } else {
                                if (ar) "متبقي $remaining يوم حتى ${AgroBrain.formatTime(safeAt)} — راجع ملصق المنتج"
                                else "$remaining day(s) until ${AgroBrain.formatTime(safeAt)} — verify product label"
                            }
                    )
                }
            }
            appendLine()
            val diaryCount = PhotoDiaryStore.entries(this@MainActivity).size
            appendLine(if (ar) "صور دفتر المتابعة المحفوظة: $diaryCount" else "Saved photo diary entries: $diaryCount")
            appendLine(if (ar) "حالات الذاكرة الزراعية: ${AgroBrain.getEntries(this@MainActivity).size}" else "Learned cases: ${AgroBrain.getEntries(this@MainActivity).size}")
        }
    }

    private fun exportPrefsJson(): String {
        val out = JSONObject()
        prefs().all.forEach { (k, v) ->
            if (AiRouter.isSecretPreferenceKey(k)) return@forEach
            when (v) {
                is Set<*> -> out.put(k, JSONArray(v.toList()))
                else -> out.put(k, v)
            }
        }
        return AiRouter.sanitizeExportJson(this, out).toString(2)
    }

    private fun importPrefsJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw)
            val ed = prefs().edit()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (AiRouter.isSecretPreferenceKey(k)) continue
                when (val v = obj.get(k)) {
                    is Boolean -> ed.putBoolean(k, v)
                    is Int -> ed.putInt(k, v)
                    is Long -> ed.putLong(k, v)
                    is Double -> ed.putString(k, v.toString())
                    is JSONArray -> {
                        val set = mutableSetOf<String>()
                        for (i in 0 until v.length()) set.add(v.getString(i))
                        ed.putStringSet(k, set)
                    }
                    else -> ed.putString(k, v.toString())
                }
            }
            ed.apply()
            true
        } catch (_: Exception) { false }
    }

    // --- External AI Share (Copies prompt + targets Gemini / ChatGPT / Claude / DeepSeek) ---
    private fun sharePromptToAiApp(text: String, packageName: String? = null) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("AgroPlan Prompt", text))

        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        if (packageName != null) {
            val targeted = Intent(baseIntent).setPackage(packageName)
            try {
                startActivity(targeted)
                return
            } catch (_: Exception) {
            }
        }
        startActivity(Intent.createChooser(baseIntent, tr("مشاركة السؤال لتطبيق AI", "Share to AI App")))
    }

    @Composable
    private fun AiExternalShareRow(promptText: String) {
        val apps = listOf(
            Triple("Gemini", "com.google.android.apps.bard", Color(0xFF4285F4)),
            Triple("ChatGPT", "com.openai.chatgpt", Color(0xFF10A37F)),
            Triple("Claude", "com.anthropic.claude", Color(0xFFD97757)),
            Triple("DeepSeek", "com.deepseek.chat", Color(0xFF4D6BFE))
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                tr("↗️ أو اسأل تطبيق AI خارجي (بينسخ السؤال تلقائي):", "↗️ Ask an external AI app:"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                apps.forEach { (name, pkg, tint) ->
                    AssistChip(
                        onClick = { sharePromptToAiApp(promptText, pkg) },
                        label = { Text(name, style = MaterialTheme.typography.labelSmall) },
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f))
                    )
                }
                AssistChip(
                    onClick = { sharePromptToAiApp(promptText, null) },
                    label = { Text(tr("غيره...", "More"), style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }

    // --- Reusable Filter Dropdown Pill (Used in modern LedgerSheet) ---
    @Composable
    private fun FilterDropdownPill(
        label: String,
        options: List<Pair<String, String>>,
        selectedKey: String,
        onSelect: (String) -> Unit,
        modifier: Modifier = Modifier,
        iconForKey: (String) -> String? = { null }
    ) {
        var expanded by remember { mutableStateOf(false) }
        val selectedLabel = options.firstOrNull { it.first == selectedKey }?.second ?: label
        Box(modifier) {
            Surface(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = true },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    iconForKey(selectedKey)?.let { icon ->
                        AgroGlyph(agroGlyphTypeFromLegacy(icon), iconSize = 24.dp)
                    }
                    Text(
                        selectedLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("▾", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (key, text) ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                iconForKey(key)?.let { icon -> AgroGlyph(agroGlyphTypeFromLegacy(icon), iconSize = 24.dp) }
                                Text(
                                    text,
                                    fontWeight = if (key == selectedKey) FontWeight.Bold else FontWeight.Normal,
                                    color = if (key == selectedKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        },
                        onClick = {
                            onSelect(key)
                            expanded = false
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun SegmentedBar(
        labels: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        modifier: Modifier = Modifier
    ) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            tonalElevation = 1.dp
        ) {
            Row(
                Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                labels.forEachIndexed { idx, label ->
                    val isSel = selectedIndex == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { onSelect(idx) }
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun NotificationGateCard() {
        var dismissed by remember { mutableStateOf(prefs().getBoolean("notif_gate_dismissed", false)) }
        if (Build.VERSION.SDK_INT < 33 || notifGranted || dismissed) return
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("\uD83D\uDD14 فعّل الإشعارات عشان ما تنساش ميعاد المتابعة", "\uD83D\uDD14 Enable notifications for follow-up alerts"),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    tr("بنبعتلك تنبيه بعد الرش تقدر تسجّل منه «تم» أو «تخطي» من بره التطبيق.",
                        "We send a reminder after spraying with quick Done / Skip actions."),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(tr("تفعيل", "Allow")) }
                    TextButton(onClick = {
                        dismissed = true
                        prefs().edit().putBoolean("notif_gate_dismissed", true).apply()
                    }) { Text(tr("لاحقاً", "Later")) }
                }
            }
        }
    }

    @Composable
    fun CommandHero(crops: List<JSONObject>, location: FarmLocation, onLocationChange: (FarmLocation) -> Unit, ledgerVersion: Int) {
        val ar = lang() == "ar"
        val visualProfile = LocalUiSettings.current.visualProfile()
        val activeUiSettings = LocalUiSettings.current
        val experienceMode = if (activeUiSettings.powerSaver) {
            VisualExperienceMode.STANDARD
        } else activeUiSettings.experienceMode
        val currentSeason = FarmSeasonLogic.season(java.time.LocalDate.now(), location.latitude, SeasonPreview.AUTO)
        val heroColors = when (experienceMode) {
            VisualExperienceMode.STANDARD -> listOf(Color(0xFF0A241A), Color(0xFF1B5E3F))
            VisualExperienceMode.FOUR_SEASONS -> when (currentSeason) {
                FarmSeason.SPRING -> listOf(Color(0xFF243A2D), Color(0xFF75615A))
                FarmSeason.SUMMER -> listOf(Color(0xFF0A342B), Color(0xFF24745B))
                FarmSeason.AUTUMN -> listOf(Color(0xFF49311F), Color(0xFF9A5C31))
                FarmSeason.WINTER -> listOf(Color(0xFF283C4C), Color(0xFF56717D))
            }
            VisualExperienceMode.LIVE_SKY -> {
                val isDark = LocalUiSettings.current.themeMode.isDark(isSystemInDarkTheme())
                when {
                    isDark && java.time.LocalTime.now().hour !in 6..19 -> listOf(Color(0xFF1D2744), Color(0xFF39506F))
                    isDark -> listOf(Color(0xFF2A5360), Color(0xFF325A45))
                    else -> listOf(Color(0xFF588AA1), Color(0xFF6E9B78))
                }
            }
            VisualExperienceMode.AERIAL_FARM -> listOf(Color(0xFF315A3B), Color(0xFF658B48))
            VisualExperienceMode.NEON_GARDEN -> listOf(Color(0xFF071A1B), Color(0xFF16483E))
            VisualExperienceMode.WARM_HARVEST -> listOf(Color(0xFF593A28), Color(0xFFAB6B3E))
        }
        var temp by remember(crops) { mutableStateOf(prefs().getString("w_temp", "")!!) }
        var wind by remember(crops) { mutableStateOf(prefs().getString("w_wind", "")!!) }
        var rain by remember(crops) { mutableStateOf(prefs().getString("w_rain", "")!!) }
        var showLocationPicker by remember { mutableStateOf(false) }

        LaunchedEffect(location.latitude, location.longitude) {
            withContext(Dispatchers.IO) {
                try {
                    val json = JSONObject(URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}&current=temperature_2m,wind_speed_10m,precipitation&timezone=auto").readText())
                    val cur = json.getJSONObject("current")
                    val t = cur.getDouble("temperature_2m").toInt().toString()
                    val w = cur.getDouble("wind_speed_10m").toInt().toString()
                    val r = cur.getDouble("precipitation").toString()
                    save("w_temp", t); save("w_wind", w); save("w_rain", r)
                    withContext(Dispatchers.Main) { temp = t; wind = w; rain = r }
                } catch (_: Exception) { }
            }
        }

        val pulse by if (visualProfile.heavyEffectsEnabled && visualProfile.animationsEnabled) {
            rememberInfiniteTransition(label = "live").animateFloat(
                0.35f,
                1f,
                infiniteRepeatable(
                    tween(visualProfile.durationMillis(1100).coerceAtLeast(1), easing = FastOutSlowInEasing),
                    RepeatMode.Reverse
                ),
                label = "alpha"
            )
        } else rememberUpdatedState(1f)

        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val day = today.get(Calendar.DAY_OF_MONTH)
        var totalTasks = 0
        var doneTasks = 0
        crops.forEach { c ->
            val id = c.getString("id")
            val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
            val plan = cropPlan(c)
            val extras = c.optJSONArray("extras")?.objects().orEmpty()
            val all = plan + extras.filter { it.optString("variety") in owned }
            val mList = all.filter { it.optInt("month") == month }
            totalTasks += mList.size
            doneTasks += mList.count { prefs().getBoolean("done_${year}_${id}_${month}_${it.optString("en")}", false) }
        }

        val totalExpense = remember(ledgerVersion) {
            var sum = 0.0
            loadLedger().objects().forEach {
                if (it.optString("type") == "expense" && entryYear(it) == year) sum += it.optDouble("amount", 0.0)
            }
            sum
        }

        if (showLocationPicker) {
            FarmLocationPickerDialog(
                initialLocation = location,
                arabic = ar,
                onSelect = onLocationChange,
                onDismiss = { showLocationPicker = false }
            )
        }

        Box(
            Modifier.fillMaxWidth()
                .clip(experienceCardShape(26.dp))
                .background(Brush.linearGradient(heroColors))
                .border(1.dp, Color(0xFF4ADE80).copy(alpha = 0.35f), experienceCardShape(26.dp))
                .padding(18.dp)
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(10.dp).alpha(pulse).background(Color(0xFF4ADE80), CircleShape))
                        Text(
                            tr("مركز إدارة المزرعة", "AGRO COMMAND"),
                            color = Color(0xFF86EFAC),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable { showLocationPicker = true }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            AgroGlyph(AgroGlyphType.LOCATION, iconSize = 18.dp)
                            Text(
                                location.name,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 170.dp)
                            )
                        }
                    }
                }

                Text(
                    tr("شهر $month \u2022 يوم $day \u2014 خطة ${digits(year.toString(), ar)}",
                        "Month $month \u2022 Day $day \u2014 Season $year"),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )

                val windVal = wind.toDoubleOrNull() ?: 0.0
                val rainVal = rain.toDoubleOrNull() ?: 0.0
                val ok = windVal <= 15 && rainVal <= 0.1
                val weatherMsg = when {
                    temp.isBlank() -> tr("جارٍ تحديث الطقس...", "Updating weather...")
                    rainVal > 0.1 -> tr("تحذير مطر: أجّل الرش الفترة دي!", "Rain alert: delay spraying!")
                    windVal > 15 -> tr("تحذير رياح ($wind كم/س): أجّل الرش!", "Wind alert ($wind km/h): hold spray!")
                    else -> tr("الجو مناسب للرش الآن", "Optimal spray window")
                }

                Surface(
                    color = (if (ok) Color(0xFF4ADE80) else Color(0xFFF87171)).copy(alpha = 0.18f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            (if (ok) "\u2705 " else "\u26a0\ufe0f ") + weatherMsg,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (temp.isNotBlank()) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    "${digits(temp, ar)}\u00b0C | ${digits(wind, ar)} km/h",
                                    color = Color(0xFFD1FAE5),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiTile(tr("مهام الشهر", "Due"), digits(totalTasks.toString(), ar), Modifier.weight(1f))
                    KpiTile(tr("تم تنفيذها", "Done"), digits(doneTasks.toString(), ar), Modifier.weight(1f))
                    KpiTile(tr("مصروفات السنة", "Year Exp."), fmt(totalExpense, ar, 0) + tr(" ج", " EGP"), Modifier.weight(1.3f))
                }
            }
        }
    }

    @Composable
    private fun WeatherForecastCard(
        location: FarmLocation,
        crops: List<JSONObject>,
        onLocationChange: (FarmLocation) -> Unit,
        modifier: Modifier = Modifier
    ) {
        val ctx = this@MainActivity
        val ar = lang() == "ar"
        var forecast by remember(location.latitude, location.longitude) { mutableStateOf<WeatherForecast?>(null) }
        var error by remember(location.latitude, location.longitude) { mutableStateOf("") }
        var loading by remember(location.latitude, location.longitude) { mutableStateOf(false) }
        var refresh by remember(location.latitude, location.longitude) { mutableIntStateOf(0) }
        var showLocationPicker by remember { mutableStateOf(false) }

        LaunchedEffect(location.latitude, location.longitude, refresh) {
            loading = true
            error = ""
            try {
                val loaded = withContext(Dispatchers.IO) { fetchWeatherForecast(location) }
                forecast = loaded
                val day = loaded.days.first()
                val arBody = when {
                    day.high >= 38.0 -> "موجة حر في ${location.name}: احمِ الشتلات وتجنب الرش وقت الذروة."
                    day.low <= 4.0 -> "احتمال صقيع في ${location.name}: احمِ الشتلات والأشجار الصغيرة وأجّل الرش."
                    else -> ""
                }
                val enBody = when {
                    day.high >= 38.0 -> "Heat alert near ${location.name}: protect young plants and avoid spraying in peak heat."
                    day.low <= 4.0 -> "Frost risk near ${location.name}: protect young plants and postpone spraying."
                    else -> ""
                }
                if (arBody.isNotBlank()) {
                    sendSevereWeatherNotification(
                        ctx,
                        "farm_${location.latitude}_${location.longitude}_${day.date}",
                        tr("تنبيه طقس للمزرعة", "Farm weather alert"),
                        tr(arBody, enBody)
                    )
                }
            } catch (e: Exception) {
                forecast = null
                error = tr(
                    "تعذر تحديث توقعات الطقس: ${e.localizedMessage ?: e.javaClass.simpleName}. تحقق من الإنترنت وحاول مجدداً.",
                    "Could not load the forecast: ${e.localizedMessage ?: e.javaClass.simpleName}. Check your connection and retry."
                )
            } finally {
                loading = false
            }
        }

        if (showLocationPicker) {
            FarmLocationPickerDialog(
                initialLocation = location,
                arabic = ar,
                onSelect = onLocationChange,
                onDismiss = { showLocationPicker = false }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().clickable { showLocationPicker = true }.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(tr("توقعات ٥ أيام", "5-day forecast"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(location.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(tr("تغيير الموقع", "Change location"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            }

            when {
                loading && forecast == null -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tr("جارٍ تحميل الطقس اليومي والساعي...", "Loading daily and hourly weather..."), style = MaterialTheme.typography.bodySmall)
                }
                error.isNotBlank() -> {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(error, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { refresh++ }) { Text(tr("إعادة المحاولة", "Retry")) }
                        }
                    }
                }
                forecast != null -> {
                    val data = forecast!!
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        data.days.forEachIndexed { index, day ->
                            OutlinedCard(Modifier.width(210.dp)) {
                                Column(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        tr(
                                            listOf("اليوم", "غداً", "بعد غد", "بعد ٣ أيام", "بعد ٤ أيام")[index],
                                            listOf("Today", "Tomorrow", "In 2 days", "In 3 days", "In 4 days")[index]
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(day.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        tr("العظمى ${day.high.toInt()}° / الصغرى ${day.low.toInt()}°", "High ${day.high.toInt()}° / Low ${day.low.toInt()}°"),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(tr("احتمال المطر ${day.rainProbability.toInt()}٪", "Rain chance ${day.rainProbability.toInt()}%"), style = MaterialTheme.typography.labelSmall)
                                    Text(tr("الرياح حتى ${day.maxWind.toInt()} كم/س", "Wind up to ${day.maxWind.toInt()} km/h"), style = MaterialTheme.typography.labelSmall)
                                    Text(tr("الرطوبة ~${day.avgHumidity.toInt()}٪", "Humidity ~${day.avgHumidity.toInt()}%"), style = MaterialTheme.typography.labelSmall)
                                    HorizontalDivider()
                                    Text(
                                        sprayWindowMessage(data.hours, ar, day.date),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 8,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    val todayForecast = data.days.first()
                    val affectedCrops = crops.mapNotNull { it.optString(if (ar) "ar" else "en").takeIf { name -> name.isNotBlank() } }.take(5)
                    val severeWeather = when {
                        todayForecast.high >= 38.0 -> if (ar) {
                            "موجة حر متوقعة للمحاصيل المسجلة${if (affectedCrops.isNotEmpty()) " (${affectedCrops.joinToString("، ")})" else ""}: ريّ حسب حاجة التربة قبل الشروق، احمِ الشتلات الصغيرة، وتجنب الرش وقت الذروة."
                        } else {
                            "Heat alert for registered crops${if (affectedCrops.isNotEmpty()) " (${affectedCrops.joinToString(", ")})" else ""}: irrigate by soil need before sunrise, protect young plants, and avoid peak-heat spraying."
                        }
                        todayForecast.low <= 4.0 -> if (ar) {
                            "احتمال صقيع للمحاصيل والأشجار المسجلة: احمِ الشتلات الصغيرة، حافظ على رطوبة معتدلة، وأجّل الرش حتى يتحسن الجو."
                        } else {
                            "Frost risk for registered crops and trees: protect young plants, maintain moderate soil moisture, and postpone spraying until conditions improve."
                        }
                        else -> ""
                    }
                    if (severeWeather.isNotBlank()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFD97706).copy(alpha = 0.14f)),
                            border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.5f))
                        ) {
                            Text(severeWeather, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Text(
                        tr("نافذة الرش لكل يوم مبنية على توقعات الساعات كاملة؛ افحص ملصق المبيد قبل الرش.", "Each day's spray window uses its full hourly forecast; always check the pesticide label."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    @Composable
    private fun KpiTile(label: String, value: String, modifier: Modifier) {
        Column(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, color = Color(0xFFD1FAE5), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }

    @Composable
    private fun ActionBannerCard(
        icon: String,
        title: String,
        subtitle: String,
        bgColor: Color,
        borderColor: Color,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        Surface(
            modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
            shape = experienceCardShape(20.dp),
            color = bgColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier.size(44.dp).clip(experienceCardShape(14.dp)).background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    AgroGlyph(agroGlyphTypeFromLegacy(icon), iconSize = 32.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun DockButton(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
        Surface(
            modifier = modifier.clickable(onClick = onClick),
            shape = experienceCardShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AgroGlyph(agroGlyphTypeFromLegacy(icon), iconSize = 34.dp)
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun AddCustomCropDialog(
        existingCrops: List<JSONObject>,
        onAdded: (String) -> Unit,
        onOpenExisting: (String) -> Unit,
        onDismiss: () -> Unit
    ) {
        val ctx = this@MainActivity
        var cropName by remember { mutableStateOf("") }
        var icon by remember { mutableStateOf("\uD83C\uDF33") }
        var selectedLibraryId by remember { mutableStateOf<String?>(null) }
        var err by remember { mutableStateOf("") }
        val suggestions = remember(cropName) { CropPlanLibrary.search(ctx, cropName) }

        val icons = listOf("\uD83C\uDF33", "\uD83C\uDF47", "\uD83E\uDED2", "\uD83C\uDF4B", "\uD83C\uDF4E", "\uD83C\uDF51", "\uD83C\uDF53", "\uD83E\uDD54", "\uD83C\uDF3E")

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\u2795 إضافة محصول جديد", "\u2795 Add New Crop")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tr("ابحث عن شجرة لإضافة خطة محلية كاملة، أو اكتب اسماً جديداً لإضافة خطة عامة قابلة للتحرير.",
                            "Search for a tree with a local annual plan, or enter a new name for an editable starter plan."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = cropName,
                        onValueChange = {
                            cropName = it
                            selectedLibraryId = null
                            err = ""
                        },
                        label = { Text(tr("اسم المحصول", "Crop name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (suggestions.isNotEmpty()) {
                        Text(tr("اقتراحات من المكتبة المحلية", "Local library suggestions"), style = MaterialTheme.typography.labelMedium)
                        suggestions.forEach { item ->
                            val existing = existingCrops.firstOrNull {
                                it.optString("id") == item.id ||
                                    AgroBrain.normalizeAr(it.optString("ar")) == AgroBrain.normalizeAr(item.ar) ||
                                    AgroBrain.normalizeAr(it.optString("en")) == AgroBrain.normalizeAr(item.en)
                            }
                            OutlinedCard(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    selectedLibraryId = item.id
                                    cropName = item.ar
                                    icon = item.icon
                                    err = if (existing != null) tr("المحصول مسجل بالفعل؛ اضغط إضافة لفتحه.", "Already registered; tap Add to open it.") else ""
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selectedLibraryId == item.id) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AgroGlyph(agroGlyphTypeFromLegacy(item.icon), iconSize = 28.dp)
                                        Text(item.ar, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(item.en, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    Text(tr("اختر أيقونة:", "Pick an icon:"), style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        icons.forEach { ic ->
                            FilterChip(
                                selected = icon == ic,
                                onClick = { icon = ic },
                                label = { AgroGlyph(agroGlyphTypeFromLegacy(ic), iconSize = 24.dp) }
                            )
                        }
                    }
                    if (err.isNotBlank()) Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            },
            dismissButton = { TextButton(onDismiss) { Text(tr("إلغاء", "Cancel")) } },
            confirmButton = {
                Button(
                    enabled = cropName.isNotBlank(),
                    onClick = {
                        val cleanName = cropName.trim()
                        val duplicate = existingCrops.firstOrNull {
                            AgroBrain.normalizeAr(it.optString("ar")) == AgroBrain.normalizeAr(cleanName) ||
                                AgroBrain.normalizeAr(it.optString("en")) == AgroBrain.normalizeAr(cleanName)
                        }
                        if (duplicate != null) {
                            err = tr("المحصول مسجل بالفعل؛ فتحنا بطاقته.", "This crop is already registered; opening its card.")
                            onOpenExisting(duplicate.optString("id"))
                            onDismiss()
                            return@Button
                        }
                        val id = selectedLibraryId ?: "custom_${System.currentTimeMillis()}"
                        val item = selectedLibraryId?.let { selectedId ->
                            CropPlanLibrary.items(ctx).firstOrNull { it.id == selectedId }
                        }
                        val cropObj = if (item != null) CropPlanLibrary.buildCrop(ctx, item, id)
                        else CropPlanLibrary.buildManualCrop(ctx, cleanName, icon, id)
                        saveCustomCrop(cropObj)
                        onAdded(id)
                        onDismiss()
                    }
                ) { Text(tr("إضافة بخطة محلية", "Add with local plan")) }
            }
        )
    }

    @Composable
    private fun OnboardingDialog(
        stepIndex: Int,
        targetRect: Rect?,
        onSwitchTab: (Int) -> Unit,
        onStepChange: (Int) -> Unit,
        onFinish: () -> Unit
    ) {
        val step = agroPlanTourSteps.getOrElse(stepIndex) { agroPlanTourSteps.first() }
        val ar = lang() == "ar"
        LaunchedEffect(stepIndex) {
            val tab = when (step.target) {
                TourTarget.HOME, TourTarget.SETTINGS, TourTarget.NONE -> 0
                TourTarget.CROPS -> 1
                TourTarget.WEATHER -> 2
                TourTarget.CAMERA -> 3
                TourTarget.FARM_LOG -> 4
            }
            onSwitchTab(tab)
        }
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onFinish,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRect(Color.Black.copy(alpha = 0.70f))
                    targetRect?.let { rect ->
                        drawRoundRect(
                            color = Color.Transparent,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()),
                            blendMode = BlendMode.Clear
                        )
                    }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(18.dp)
                        .clip(experienceCardShape(26.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AgroGlyph(
                            if (step.target == TourTarget.NONE) AgroGlyphType.CROP else when (step.target) {
                                TourTarget.HOME -> AgroGlyphType.HOME
                                TourTarget.CROPS -> AgroGlyphType.CROP
                                TourTarget.WEATHER -> AgroGlyphType.WEATHER
                                TourTarget.CAMERA -> AgroGlyphType.CAMERA
                                TourTarget.FARM_LOG -> AgroGlyphType.RECORDS
                                TourTarget.SETTINGS -> AgroGlyphType.SETTINGS
                                TourTarget.NONE -> AgroGlyphType.CROP
                            },
                            iconSize = 40.dp
                        )
                        Column(Modifier.weight(1f)) {
                            Text(if (ar) step.titleAr else step.titleEn, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text(
                                tr("الخطوة ${digits((stepIndex + 1).toString(), true)} من ${digits(agroPlanTourSteps.size.toString(), true)}",
                                    "Step ${stepIndex + 1} of ${agroPlanTourSteps.size}"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (stepIndex + 1).toFloat() / agroPlanTourSteps.size },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Text(if (ar) step.bodyAr else step.bodyEn, style = MaterialTheme.typography.bodyMedium)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            val result = TourProgress(stepIndex).skipSection(agroPlanTourSteps)
                            if (result.finished) onFinish() else onStepChange(result.index)
                        }) { Text(tr("تخطي القسم", "Skip section")) }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                enabled = stepIndex > 0,
                                onClick = { onStepChange(TourProgress(stepIndex).back().index) }
                            ) { Text(tr("رجوع", "Back")) }
                            Button(onClick = {
                                val result = TourProgress(stepIndex).next(agroPlanTourSteps.size)
                                if (result.finished) onFinish() else onStepChange(result.index)
                            }) {
                                Text(if (stepIndex == agroPlanTourSteps.lastIndex) tr("ابدأ الاستخدام", "Finish") else tr("التالي", "Next"))
                            }
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SettingsSheet(
        uiSettings: UiSettings,
        onUiSettingsChange: (UiSettings) -> Unit,
        brainVersion: Int,
        onAiSettings: () -> Unit,
        onBrain: () -> Unit,
        onOfficialSources: () -> Unit,
        onFarmLearning: () -> Unit,
        onMix: () -> Unit,
        onBackup: () -> Unit,
        onTestNotif: () -> Unit,
        onReplayTour: () -> Unit,
        onToggleLang: () -> Unit,
        onDismiss: () -> Unit
    ) {
        val brainStats = remember(brainVersion) { AgroBrain.getStats(this@MainActivity) }
        var notificationsEnabled by remember {
            mutableStateOf(prefs().getBoolean("notifications_enabled", true))
        }
        val lastPlanReview = prefs().getLong("plan_review_last_ts", 0L)
        val planReviewError = prefs().getString("plan_review_last_error", "") ?: ""
        val modeLabel = tr(
            "تبديل تلقائي بين Gemini وOpenRouter",
            "Automatic Gemini / OpenRouter fallback"
        )
        val used = AiRouter.getTodayUsage(this@MainActivity)
        val lim = AiRouter.getDailyLimit(this@MainActivity)

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgroGlyph(AgroGlyphType.SETTINGS, iconSize = 34.dp)
                    Text(
                        tr("الإعدادات والأدوات", "Settings & Tools"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("المظهر", "Theme"), fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = uiSettings.themeMode == mode,
                                    onClick = { onUiSettingsChange(uiSettings.copy(themeMode = mode)) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> tr("النظام", "System")
                                                ThemeMode.DARK_GLOWING -> tr("داكن", "Dark glow")
                                                ThemeMode.HIGH_CONTRAST_LIGHT -> tr("فاتح واضح", "High contrast")
                                            },
                                            maxLines = 1,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text(tr("المظهر يتغير فوراً دون إعادة تشغيل.", "Theme changes apply immediately."), style = MaterialTheme.typography.labelSmall)
                    }
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("تجربة العرض", "Visual experience"), fontWeight = FontWeight.Bold)
                        val modes = VisualExperienceMode.entries
                        modes.chunked(3).forEach { rowModes ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                rowModes.forEach { mode ->
                                    val label = when (mode) {
                                        VisualExperienceMode.STANDARD -> tr("عادي", "Standard")
                                        VisualExperienceMode.FOUR_SEASONS -> tr("الفصول الأربعة", "Four seasons")
                                        VisualExperienceMode.LIVE_SKY -> tr("السماء الحية", "Live sky")
                                        VisualExperienceMode.AERIAL_FARM -> tr("مزرعة جوية", "Aerial farm")
                                        VisualExperienceMode.NEON_GARDEN -> tr("حديقة مضيئة", "Neon garden")
                                        VisualExperienceMode.WARM_HARVEST -> tr("حصاد دافئ", "Warm harvest")
                                    }
                                    FilterChip(
                                        selected = uiSettings.experienceMode == mode,
                                        onClick = { onUiSettingsChange(uiSettings.copy(experienceMode = mode)) },
                                        label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(3 - rowModes.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        Text(tr("معاينة الموسم", "Season preview"), fontWeight = FontWeight.SemiBold)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SeasonPreview.entries.forEach { preview ->
                                FilterChip(
                                    selected = uiSettings.seasonPreview == preview,
                                    onClick = { onUiSettingsChange(uiSettings.copy(seasonPreview = preview)) },
                                    label = {
                                        Text(
                                            when (preview) {
                                                SeasonPreview.AUTO -> tr("تلقائي", "Auto")
                                                SeasonPreview.SPRING -> tr("ربيع", "Spring")
                                                SeasonPreview.SUMMER -> tr("صيف", "Summer")
                                                SeasonPreview.AUTUMN -> tr("خريف", "Autumn")
                                                SeasonPreview.WINTER -> tr("شتاء", "Winter")
                                            },
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }
                        Text(
                            tr("تُحسب الفصول تلقائياً حسب موقع الأرض ونصف الكرة؛ ويمكن اختيار فصل للمعاينة.", "Seasons follow each plot's hemisphere; choose one to preview."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("الأداء والحركة", "Performance and motion"), fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PerformanceMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = uiSettings.performanceMode == mode,
                                    onClick = { onUiSettingsChange(uiSettings.copy(performanceMode = mode)) },
                                    label = {
                                        Text(
                                            mode.storedValue.replaceFirstChar { it.uppercase() },
                                            maxLines = 1,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Text(
                            when (uiSettings.performanceMode) {
                                PerformanceMode.ULTRA -> tr("حركة وتأثيرات كاملة.", "Full animations and visual effects.")
                                PerformanceMode.BALANCED -> tr("حركة معتدلة للأجهزة المتوسطة.", "Moderate motion for mid-range devices.")
                                PerformanceMode.LITE -> tr("حركة وتأثيرات أقل للاستجابة القصوى.", "Minimal motion for maximum responsiveness.")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("توفير الطاقة", "Power Saver"), fontWeight = FontWeight.SemiBold)
                                Text(
                                    tr("تقليل المؤثرات وإبطاء الفحوصات بالخلفية.", "Reduce effects and background check frequency."),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = uiSettings.powerSaver,
                                onCheckedChange = { onUiSettingsChange(uiSettings.copy(powerSaver = it)) }
                            )
                        }
                    }
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(tr("تنبيهات الطقس ومتابعة الرش", "Weather and spray alerts"), fontWeight = FontWeight.Bold)
                            Text(tr("حرارة شديدة، صقيع، ومتابعة بعد الرش", "Heat, frost, and post-spray reminders"), style = MaterialTheme.typography.labelSmall)
                        }
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = {
                                notificationsEnabled = it
                                prefs().edit().putBoolean("notifications_enabled", it).apply()
                            }
                        )
                    }
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val reviewInterval = uiSettings.visualProfile().planReviewIntervalDays
                        Text(
                            tr(
                                "مراجعة خطة المخاطر كل ${digits(reviewInterval.toString(), true)} يوماً",
                                "$reviewInterval-day crop-risk review"
                            ),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (lastPlanReview > 0L) tr("آخر تحديث: ${AgroBrain.formatTime(lastPlanReview)}", "Last update: ${AgroBrain.formatTime(lastPlanReview)}")
                            else tr(
                                "أول مراجعة آلية مجدولة بعد ${digits(reviewInterval.toString(), true)} يوماً.",
                                "First automatic review is scheduled in $reviewInterval days."
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (planReviewError.isNotBlank()) {
                            Text(
                                tr("آخر محاولة: $planReviewError", "Last attempt: $planReviewError"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                ActionBannerCard(
                    icon = "\uD83E\uDD16",
                    title = tr("إعدادات الذكاء الاصطناعي (AI Hub)", "AI Hub Settings"),
                    subtitle = tr("الوضع: $modeLabel • اليوم: $used / $lim طلب", "Mode: $modeLabel • Today: $used / $lim"),
                    bgColor = Color(0xFF0F2F3F).copy(alpha = 0.14f),
                    borderColor = Color(0xFF38BDF8).copy(alpha = 0.45f),
                    onClick = { onDismiss(); onAiSettings() }
                )

                ActionBannerCard(
                    icon = "\uD83E\uDDE0",
                    title = tr("عقل التطبيق وربط Google Drive", "AgroBrain & Drive Sync"),
                    subtitle = tr(
                        "خبرات: ${brainStats.entriesCount} • تنبيهات: ${brainStats.alertsCount} • ${if (brainStats.driveLinked) "Drive مربوط ✅" else "غير مربوط"}",
                        "Learned: ${brainStats.entriesCount} • Alerts: ${brainStats.alertsCount}"
                    ),
                    bgColor = Color(0xFF2D1B4E).copy(alpha = 0.16f),
                    borderColor = Color(0xFFA78BFA).copy(alpha = 0.55f),
                    onClick = { onDismiss(); onBrain() }
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DockButton("\uD83D\uDD0E", tr("المصادر الرسمية", "Official sources"), Modifier.weight(1f)) {
                        onDismiss(); onOfficialSources()
                    }
                    DockButton("\uD83E\uDDE0", tr("تعلّم الأرض", "Plot learning"), Modifier.weight(1f)) {
                        onDismiss(); onFarmLearning()
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DockButton("\uD83E\uDDEA", tr("فحص الخلط", "Mix Check"), Modifier.weight(1f)) { onDismiss(); onMix() }
                    DockButton("\uD83D\uDCBE", tr("نسخ احتياطي", "Backup"), Modifier.weight(1f)) { onDismiss(); onBackup() }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DockButton("\uD83D\uDD14", tr("اختبار الإشعار الآن", "Test notification now"), Modifier.weight(1f)) { onDismiss(); onTestNotif() }
                    DockButton("\uD83C\uDF10", tr("اللغة: عربي/EN", "Language"), Modifier.weight(1f)) { onDismiss(); onToggleLang() }
                }

                OutlinedButton(
                    onClick = { onDismiss(); onReplayTour() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AgroGlyph(AgroGlyphType.CROP, iconSize = 24.dp)
                        Text(tr("إعادة الجولة التعريفية بالتطبيق", "Replay App Walkthrough"))
                    }
                }

                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("إغلاق", "Close")) }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun App(
        uiSettings: UiSettings,
        onUiSettingsChange: (UiSettings) -> Unit
    ) {
        var plotsVersion by remember { mutableIntStateOf(0) }
        var customVersion by remember { mutableIntStateOf(0) }
        var activePlotId by rememberSaveable { mutableStateOf(PlotStore.activePlotId(this@MainActivity)) }
        val plots = remember(plotsVersion) { PlotStore.load(this@MainActivity).plots }
        val crops = remember(customVersion, activePlotId, plotsVersion) { loadCustomCrops() }

        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        var homeTab by rememberSaveable { mutableIntStateOf(0) }
        var farmLocation by remember(activePlotId) {
            mutableStateOf(farmLocationOrLegacy())
        }
        val saveFarmLocation: (FarmLocation) -> Unit = { location ->
            farmLocation = location
            farmLocationRepository().save(location)
        }
        val activeSeason = FarmSeasonLogic.season(
            java.time.LocalDate.now(),
            farmLocation.latitude,
            uiSettings.seasonPreview
        )
        val visualProfile = uiSettings.visualProfile()
        val backgroundPhase by if (
            visualProfile.animationsEnabled &&
            uiSettings.experienceMode != VisualExperienceMode.STANDARD
        ) {
            rememberInfiniteTransition(label = "farm-background").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(9000, easing = LinearEasing),
                    RepeatMode.Reverse
                ),
                label = "farm-background-phase"
            )
        } else rememberUpdatedState(0f)
        val sceneHour = java.time.LocalTime.now().hour
        val sceneIsNight = sceneHour !in 6..19
        val sceneIsDarkTheme = uiSettings.themeMode.isDark(isSystemInDarkTheme())
        val sceneBaseColor = MaterialTheme.colorScheme.background

        var showSettings by remember { mutableStateOf(false) }
        var showOnboarding by remember {
            mutableStateOf(!prefs().getBoolean("onboarding_done_v2", false))
        }
        var tourStep by rememberSaveable {
            mutableIntStateOf(prefs().getInt("onboarding_step_v3", 0).coerceIn(0, agroPlanTourSteps.lastIndex))
        }
        var tourTargetRect by remember { mutableStateOf<Rect?>(null) }
        fun tourTargetModifier(target: TourTarget): Modifier {
            if (!showOnboarding || agroPlanTourSteps.getOrNull(tourStep)?.target != target) return Modifier
            return Modifier.onGloballyPositioned { coordinates ->
                tourTargetRect = coordinates.boundsInWindow()
            }
        }
        val saveTourStep: (Int) -> Unit = { index ->
            tourStep = index.coerceIn(0, agroPlanTourSteps.lastIndex)
            tourTargetRect = null
            prefs().edit().putInt("onboarding_step_v3", tourStep).apply()
        }
        var showAddCrop by remember { mutableStateOf(false) }
        var showPlotNotebook by remember { mutableStateOf(false) }

        var showShop by remember { mutableStateOf(false) }
        var showLedger by remember { mutableStateOf(false) }
        var showBackup by remember { mutableStateOf(false) }
        var showHistory by remember { mutableStateOf(false) }
        var showMix by remember { mutableStateOf(false) }
        var showScanner by rememberSaveable { mutableStateOf(false) }
        var showSeasonal by remember { mutableStateOf(false) }
        var showAiSettings by remember { mutableStateOf(false) }
        var showBrain by remember { mutableStateOf(false) }
        var showVoiceAssistant by remember { mutableStateOf(false) }
        var showPhotoDiary by remember { mutableStateOf(false) }
        var showSourceRegistry by remember { mutableStateOf(false) }
        var showFarmLearning by remember { mutableStateOf(false) }
        var showNotifications by remember { mutableStateOf(false) }
        var focusedUpdateId by rememberSaveable { mutableStateOf("") }
        var farmReportBusy by remember { mutableStateOf(false) }
        var farmReportStatus by remember { mutableStateOf("") }
        var farmReportError by remember { mutableStateOf(false) }
        var ledgerVersion by remember { mutableIntStateOf(0) }
        var brainVersion by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        val farmReportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf")
        ) { uri ->
            if (uri == null) {
                farmReportStatus = tr("تم إلغاء تصدير التقرير.", "Report export cancelled.")
                farmReportError = false
            } else {
                val report = buildFarmReportText(crops)
                farmReportBusy = true
                farmReportStatus = ""
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { FarmReportPdf.write(this@MainActivity, uri, report) }
                        farmReportStatus = tr("تم حفظ تقرير PDF في الموقع الذي اخترته.", "PDF report saved to the selected location.")
                        farmReportError = false
                    } catch (e: Exception) {
                        farmReportStatus = tr(
                            "تعذر إنشاء التقرير: ${e.localizedMessage ?: e.javaClass.simpleName}",
                            "Could not create report: ${e.localizedMessage ?: e.javaClass.simpleName}"
                        )
                        farmReportError = true
                    } finally {
                        farmReportBusy = false
                    }
                }
            }
        }

        LaunchedEffect(incomingNotificationIntent) {
            val routeIntent = incomingNotificationIntent ?: return@LaunchedEffect
            val plotId = routeIntent.getStringExtra("plotId")
            val plot = plots.firstOrNull { it.id == plotId }
            if (plot != null) {
                PlotStore.select(this@MainActivity, plot.id)
                activePlotId = plot.id
                customVersion++
            }
            val cropId = routeIntent.getStringExtra("cropId").orEmpty()
            val targetPlotContext = plot?.let { PlotStore.inPlot(this@MainActivity, it.id) }
            val targetCrops = targetPlotContext?.let {
                JSONArray(it.prefs().getString("custom_crops_v1", "[]") ?: "[]").objects()
            } ?: crops
            val route = routeIntent.getStringExtra("route").orEmpty()
            when (route) {
                "weather" -> {
                    homeTab = 2
                    routeIntent.getStringExtra("noticeId")?.let { noticeId ->
                        val item = plot?.let {
                            FarmNotificationCenter.items(this@MainActivity, it.id, it.nameAr)
                                .firstOrNull { notice -> notice.id == noticeId }
                        }
                        if (item != null) FarmNotificationCenter.markRead(this@MainActivity, item)
                    }
                }
                "follow_up", "outbreak", "official_update" -> {
                    homeTab = 1
                    selected = cropId.takeIf { id -> targetCrops.any { it.optString("id") == id } }
                    focusedUpdateId = routeIntent.getStringExtra("updateId").orEmpty()
                    if (selected == null) showNotifications = true
                }
                else -> showNotifications = true
            }
            incomingNotificationIntent = null
        }

        val crop = crops.firstOrNull { it.getString("id") == selected }
        BackHandler(crop != null) { selected = null }

        if (showPlotNotebook) {
            PlotNotebookDialog(
                plots = plots,
                activePlotId = activePlotId,
                arabic = lang() == "ar",
                onSelect = { plot ->
                    PlotStore.select(this@MainActivity, plot.id)
                    activePlotId = plot.id
                    selected = null
                    customVersion++
                    showPlotNotebook = false
                },
                onCreate = { nameAr, nameEn ->
                    val plot = PlotStore.create(this@MainActivity, nameAr, nameEn)
                    activePlotId = plot.id
                    selected = null
                    plotsVersion++
                    customVersion++
                    showPlotNotebook = false
                },
                onRename = { id, nameAr, nameEn ->
                    PlotStore.rename(this@MainActivity, id, nameAr, nameEn)
                    plotsVersion++
                },
                onDelete = { plot ->
                    PlotStore.delete(this@MainActivity, plot.id)
                    activePlotId = PlotStore.activePlotId(this@MainActivity)
                    selected = null
                    plotsVersion++
                    customVersion++
                },
                onDismiss = { showPlotNotebook = false }
            )
        }

        if (showOnboarding) {
            OnboardingDialog(
                stepIndex = tourStep,
                targetRect = tourTargetRect,
                onSwitchTab = { t -> selected = null; homeTab = t },
                onStepChange = saveTourStep,
                onFinish = {
                    prefs().edit().putBoolean("onboarding_done_v2", true).apply()
                    prefs().edit().remove("onboarding_step_v3").apply()
                    homeTab = 0
                    showOnboarding = false
                }
            )
        }
        if (showAddCrop) {
            AddCustomCropDialog(
                existingCrops = crops,
                onAdded = { id ->
                    customVersion++
                    selected = id
                    homeTab = 1
                },
                onOpenExisting = { id -> selected = id },
                onDismiss = { showAddCrop = false }
            )
        }
        if (showSettings) {
            SettingsSheet(
                uiSettings = uiSettings,
                onUiSettingsChange = onUiSettingsChange,
                brainVersion = brainVersion,
                onAiSettings = { showAiSettings = true },
                onBrain = { showBrain = true },
                onOfficialSources = { showSourceRegistry = true },
                onFarmLearning = { showFarmLearning = true },
                onMix = { showMix = true },
                onBackup = { showBackup = true },
                onTestNotif = {
                    if (Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                    } else {
                        testFollowUpNow(this@MainActivity)
                    }
                },
                onReplayTour = { saveTourStep(0); showOnboarding = true },
                onToggleLang = {
                    val nextLanguage = if (lang() == "ar") "en" else "ar"
                    save("lang", nextLanguage)
                    if (Build.VERSION.SDK_INT >= 33) {
                        getSystemService(LocaleManager::class.java)
                            .applicationLocales = LocaleList.forLanguageTags(nextLanguage)
                    }
                    recreate()
                },
                onDismiss = { showSettings = false }
            )
        }
        if (showShop) ShoppingSheet(crops) { showShop = false }
        if (showLedger) LedgerSheet(crops, { ledgerVersion++ }) { showLedger = false }
        if (showBackup) BackupDialog { showBackup = false; recreate() }
        if (showHistory) SprayHistorySheet(crops) { showHistory = false }
        if (showMix) MixCheckDialog { showMix = false }
        if (showScanner) SmartScannerDialog(onBrainUpdated = { brainVersion++ }) { showScanner = false }
        if (showVoiceAssistant) VoiceAssistantDialog { showVoiceAssistant = false }
        if (showPhotoDiary) PhotoDiaryDialog { showPhotoDiary = false }
        if (showSeasonal) SeasonalSheet(
            onBrainUpdated = { brainVersion++ },
            onCropAdded = { customVersion++ }
        ) { showSeasonal = false }
        if (showAiSettings) AiSettingsDialog { showAiSettings = false }
        if (showBrain) BrainDialog(onChanged = { brainVersion++ }) { showBrain = false }
        if (showSourceRegistry) OfficialSourceRegistryDialog(
            context = this@MainActivity,
            arabic = lang() == "ar",
            onDismiss = { showSourceRegistry = false }
        )
        if (showFarmLearning) FarmLearningDialog(
            context = this@MainActivity,
            plots = plots,
            initialPlotId = activePlotId,
            arabic = lang() == "ar",
            onDismiss = { showFarmLearning = false }
        )
        val notificationItems = remember(plotsVersion, customVersion, activePlotId, brainVersion, notificationVersion) {
            plots.flatMap { plot ->
                FarmNotificationCenter.items(
                    this@MainActivity,
                    plot.id,
                    if (lang() == "ar") plot.nameAr else plot.nameEn
                )
            }.sortedByDescending { it.createdAt }
        }
        if (showNotifications) {
            FarmNotificationDialog(
                items = notificationItems,
                plotNames = plots.associate { it.id to if (lang() == "ar") it.nameAr else it.nameEn },
                arabic = lang() == "ar",
                onSelect = { item ->
                    FarmNotificationCenter.markRead(this@MainActivity, item)
                    notificationVersion++
                    val plot = plots.firstOrNull { it.id == item.plotId }
                    if (plot != null) {
                        PlotStore.select(this@MainActivity, plot.id)
                        activePlotId = plot.id
                        customVersion++
                    }
                    if (item.type == "weather") {
                        homeTab = 2
                        selected = null
                    } else {
                        homeTab = 1
                        val targetContext = plot?.let { PlotStore.inPlot(this@MainActivity, it.id) }
                        val targetCrops = targetContext?.let {
                            JSONArray(it.prefs().getString("custom_crops_v1", "[]") ?: "[]").objects()
                        }.orEmpty()
                        selected = item.cropId.takeIf { id -> targetCrops.any { it.optString("id") == id } }
                        focusedUpdateId = item.updateId
                    }
                    showNotifications = false
                },
                onDismiss = { showNotifications = false }
            )
        }

        Scaffold(
            modifier = Modifier.fillMaxSize().drawBehind {
                drawExperienceScene(
                    if (uiSettings.powerSaver) VisualExperienceMode.STANDARD else uiSettings.experienceMode,
                    activeSeason,
                    backgroundPhase,
                    sceneIsNight,
                    sceneIsDarkTheme,
                    sceneBaseColor
                )
            },
            containerColor = Color.Transparent,
            bottomBar = {
                if (crop == null) {
                    val destinations = listOf(
                        Triple("\uD83C\uDFE0", tr("الرئيسية", "Home"), 0),
                        Triple("\uD83C\uDF31", tr("المحاصيل والخطط", "Crops & plans"), 1),
                        Triple("\uD83C\uDF24", tr("الطقس والرش", "Weather & spray"), 2),
                        Triple("\uD83D\uDCF7", tr("الكاميرا الذكية", "Smart camera"), 3),
                        Triple("\uD83D\uDCCB", tr("السجل", "Farm log"), 4)
                    )
                    val navigationColor = when (uiSettings.experienceMode) {
                        VisualExperienceMode.STANDARD -> MaterialTheme.colorScheme.surface
                        VisualExperienceMode.FOUR_SEASONS -> MaterialTheme.colorScheme.secondaryContainer
                        VisualExperienceMode.LIVE_SKY -> if (sceneIsDarkTheme) Color(0xFF22334B) else Color(0xFFD9EEF0)
                        VisualExperienceMode.AERIAL_FARM -> if (sceneIsDarkTheme) Color(0xFF26392D) else Color(0xFFDFEAD8)
                        VisualExperienceMode.NEON_GARDEN -> if (sceneIsDarkTheme) Color(0xFF0A2422) else Color(0xFFCDEBE0)
                        VisualExperienceMode.WARM_HARVEST -> if (sceneIsDarkTheme) Color(0xFF38291F) else Color(0xFFF5E2C7)
                    }
                    NavigationBar(
                        containerColor = navigationColor.copy(alpha = .96f),
                        tonalElevation = if (uiSettings.experienceMode == VisualExperienceMode.NEON_GARDEN) 8.dp else 2.dp
                    ) {
                        destinations.forEach { (icon, label, index) ->
                            NavigationBarItem(
                                selected = homeTab == index,
                                onClick = { homeTab = index },
                                icon = {
                                    AgroGlyph(
                                        agroGlyphTypeFromLegacy(icon),
                                        iconSize = 28.dp,
                                        selected = homeTab == index
                                    )
                                },
                                label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = if (uiSettings.experienceMode == VisualExperienceMode.NEON_GARDEN) {
                                        if (sceneIsDarkTheme) Color(0xFF285B50) else Color(0xFFB4D9C9)
                                    } else MaterialTheme.colorScheme.secondaryContainer
                                )
                            )
                        }
                    }
                }
            },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                    title = {
                        val title = crop?.getString(lang()) ?: when (homeTab) {
                            1 -> tr("المحاصيل والخطط", "Crops & plans")
                            2 -> tr("الطقس والرش", "Weather & spray")
                            3 -> tr("الكاميرا الذكية", "Smart camera")
                            4 -> tr("سجل المزرعة", "Farm log")
                            else -> stringResource(R.string.app)
                        }
                        if (crop == null && homeTab == 0) {
                            AgroWordmark(arabic = lang() == "ar")
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val glyph = when (homeTab) {
                                    1 -> AgroGlyphType.CROP
                                    2 -> AgroGlyphType.WEATHER
                                    3 -> AgroGlyphType.CAMERA
                                    4 -> AgroGlyphType.RECORDS
                                    else -> AgroGlyphType.CROP
                                }
                                AgroGlyph(glyph, iconSize = 30.dp)
                                Text(title, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    navigationIcon = {
                        if (crop != null) {
                            TextButton({ selected = null }) { Text(tr("رجوع", "Back"), fontWeight = FontWeight.SemiBold) }
                        }
                    },
                    actions = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val activePlot = plots.firstOrNull { it.id == activePlotId }
                            val unread = activePlot?.let {
                                FarmNotificationCenter.unreadCount(
                                    this@MainActivity,
                                    it.id,
                                    if (lang() == "ar") it.nameAr else it.nameEn
                                )
                            } ?: 0
                            IconButton(onClick = { showNotifications = true }) {
                                Box {
                                    Icon(Icons.Default.Notifications, tr("التنبيهات", "Notifications"), tint = MaterialTheme.colorScheme.primary)
                                    if (unread > 0) {
                                        Text(
                                            digits(unread.coerceAtMost(99).toString(), lang() == "ar"),
                                            modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.error)
                                                .padding(horizontal = 4.dp),
                                            color = MaterialTheme.colorScheme.onError,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                            Surface(
                                modifier = Modifier.padding(end = 8.dp).size(40.dp).clip(CircleShape)
                                    .then(tourTargetModifier(TourTarget.SETTINGS))
                                    .clickable { showSettings = true },
                                color = MaterialTheme.colorScheme.surface,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Settings, tr("الإعدادات", "Settings"), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (crop == null && homeTab in 0..1) {
                    FloatingActionButton(
                        onClick = {
                            if (plots.isEmpty()) showPlotNotebook = true
                            else showAddCrop = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = if (plots.isEmpty()) tr("إضافة أول أرض", "Add first plot")
                            else tr("إضافة محصول", "Add crop"),
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        ) { pad ->
            Column(
                Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedContent(
                    targetState = homeTab to selected,
                    transitionSpec = {
                        if (visualProfile.animationsEnabled) {
                            val duration = visualProfile.durationMillis(240).coerceAtLeast(1)
                            (fadeIn(tween(duration)) + slideInHorizontally(
                                animationSpec = tween(duration),
                                initialOffsetX = { width -> if (lang() == "ar") width / 18 else -width / 18 }
                            )) togetherWith fadeOut(tween(duration))
                        } else EnterTransition.None togetherWith ExitTransition.None
                    },
                    label = "farm-section-transition"
                ) { (visibleTab, visibleCropId) ->
                    val visibleCrop = visibleCropId?.let { id -> crops.firstOrNull { it.optString("id") == id } }
                    if (visibleCrop == null) {
                    when (visibleTab) {
                        0 -> {
                            if (plots.isEmpty()) {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.HOME))) {
                                    EmptyPlotsState(lang() == "ar") { showPlotNotebook = true }
                                }
                            } else {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.HOME))) {
                                    PlotSwitcher(plots, activePlotId, lang() == "ar") { showPlotNotebook = true }
                                }
                                NotificationGateCard()
                                CommandHero(crops, farmLocation, saveFarmLocation, ledgerVersion)
                                ActionBannerCard(
                                    icon = "\uD83C\uDF31",
                                    title = tr("المحاصيل والخطط", "Crops & plans"),
                                    subtitle = tr("${crops.size} محاصيل وأشجار مسجلة في الأرض الحالية.", "${crops.size} crops and trees in the current plot."),
                                    bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                                    onClick = { homeTab = 1 }
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DockButton("\uD83C\uDF24", tr("توقعات الطقس", "Weather"), Modifier.weight(1f)) { homeTab = 2 }
                                    DockButton("\uD83D\uDCF7", tr("تشخيص بالكاميرا", "AI camera"), Modifier.weight(1f)) { homeTab = 3 }
                                }
                            }
                        }

                        1 -> {
                            if (plots.isEmpty()) {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.CROPS))) {
                                    EmptyPlotsState(lang() == "ar") { showPlotNotebook = true }
                                }
                            } else {
                                PlotSwitcher(plots, activePlotId, lang() == "ar") { showPlotNotebook = true }
                                ActionBannerCard(
                                    icon = "\uD83C\uDF31",
                                    title = tr("دليل المحاصيل الشتوية والصيفية", "Winter and summer crop guide"),
                                    subtitle = tr("اختر محصولاً لتسجيله في الأرض الحالية مع خطة تأسيس ومتابعة.", "Add a crop to the current plot with a planting and care plan."),
                                    bgColor = Color(0xFF1B5E3F).copy(alpha = 0.12f),
                                    borderColor = Color(0xFF3DA35D).copy(alpha = 0.35f),
                                    modifier = tourTargetModifier(TourTarget.CROPS),
                                    onClick = { showSeasonal = true }
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(tr("محاصيل وأشجار الأرض", "Crops and trees in this plot"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { showAddCrop = true }) { Text(tr("إضافة", "Add")) }
                                }
                                crops.forEach { c ->
                                    Block(
                                        c = c,
                                        open = { selected = c.getString("id") },
                                        onDeleteCustom = if (c.optBoolean("isCustom", false)) {
                                            {
                                                deleteCustomCrop(c.getString("id"))
                                                customVersion++
                                            }
                                        } else null
                                    )
                                }
                            }
                        }

                        2 -> {
                            if (plots.isEmpty()) {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.WEATHER))) {
                                    EmptyPlotsState(lang() == "ar") { showPlotNotebook = true }
                                }
                            } else WeatherForecastCard(
                                farmLocation,
                                crops,
                                saveFarmLocation,
                                tourTargetModifier(TourTarget.WEATHER)
                            )
                        }

                        3 -> {
                            if (plots.isEmpty()) {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.CAMERA))) {
                                    EmptyPlotsState(lang() == "ar") { showPlotNotebook = true }
                                }
                            } else {
                                ActionBannerCard(
                                    icon = "\uD83D\uDCF7",
                                    title = tr("تشخيص النبات أو فحص العبوة", "Diagnose a plant or inspect a product"),
                                    subtitle = tr("التقط صورة أو اختر صوراً، ثم احفظ التشخيص تلقائياً في ذاكرة التطبيق.", "Capture or select photos; successful diagnoses are saved to local memory."),
                                    bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    modifier = tourTargetModifier(TourTarget.CAMERA),
                                    onClick = { showScanner = true }
                                )
                                ActionBannerCard(
                                    icon = "\uD83E\uDDE0",
                                    title = tr("الذاكرة الزراعية دون إنترنت", "Offline farm memory"),
                                    subtitle = tr("ابحث في الحالات التي تعلمها التطبيق ومكتبة الأمراض المرفقة.", "Search learned cases and the bundled disease library."),
                                    bgColor = MaterialTheme.colorScheme.surface,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    onClick = { showBrain = true }
                                )
                            }
                        }

                        4 -> {
                            if (plots.isEmpty()) {
                                Box(Modifier.fillMaxWidth().then(tourTargetModifier(TourTarget.FARM_LOG))) {
                                    EmptyPlotsState(lang() == "ar") { showPlotNotebook = true }
                                }
                            } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                DockButton("\uD83D\uDED2", tr("المشتريات", "Shopping"), Modifier.weight(1f).then(tourTargetModifier(TourTarget.FARM_LOG))) { showShop = true }
                                DockButton("\uD83D\uDCCB", tr("سجل الرش", "Spray Log"), Modifier.weight(1f)) { showHistory = true }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                DockButton("\uD83D\uDCF7", tr("دفتر الصور", "Photo diary"), Modifier.weight(1f)) { showPhotoDiary = true }
                                DockButton("\uD83E\uDDEA", tr("فحص الخلط", "Tank mix"), Modifier.weight(1f)) { showMix = true }
                                DockButton("\uD83C\uDF99", tr("مساعد صوتي", "Voice assistant"), Modifier.weight(1f)) { showVoiceAssistant = true }
                            }
                            OutlinedButton(
                                enabled = !farmReportBusy,
                                onClick = { farmReportLauncher.launch("AgroPlan_farm_report.pdf") },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (farmReportBusy) tr("جارٍ إنشاء التقرير…", "Creating report…") else tr("تصدير تقرير المزرعة PDF", "Export farm report PDF"))
                            }
                            if (farmReportStatus.isNotBlank()) {
                                Text(
                                    farmReportStatus,
                                    color = if (farmReportError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            ActionBannerCard(
                                icon = "\uD83D\uDCB0",
                                title = tr("دفتر الحسابات والأرباح", "Farm Ledger & Profit"),
                                subtitle = tr("تصميم جديد بفلاتر سريعة، كارت صافي الربح، وإضافة عمليات في نافذة مستقلة.", "Clean dropdown filters, profit hero card, and dedicated add modal."),
                                bgColor = MaterialTheme.colorScheme.surface,
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                                onClick = { showLedger = true }
                            )
                            }
                        }
                    }
                    } else {
                    key(visibleCropId, brainVersion, focusedUpdateId) {
                        Detail(
                            visibleCrop,
                            focusedUpdateId = focusedUpdateId,
                            onUpdateHandled = { focusedUpdateId = "" },
                            onBrainUpdated = { brainVersion++ }
                        )
                    }
                }
                }
            }
        }
    }

    @Composable
    private fun BrainDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        var refresh by remember { mutableIntStateOf(0) }
        var tab by remember { mutableIntStateOf(0) }
        var statusMsg by remember { mutableStateOf("") }
        var statusError by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }

        var searchQuery by remember { mutableStateOf("") }
        var addCrop by remember { mutableStateOf("") }
        var addDisease by remember { mutableStateOf("") }
        var addTreatment by remember { mutableStateOf("") }
        var aiRadarDraft by remember { mutableStateOf("") }

        var alertCrop by remember { mutableStateOf("عام") }
        var alertTitle by remember { mutableStateOf("") }
        var alertPrev by remember { mutableStateOf("") }

        var syncUrl by remember { mutableStateOf(AgroBrain.getSyncUrl(ctx)) }
        var syncToken by remember { mutableStateOf(AgroBrain.getSyncToken(ctx)) }

        val stats = remember(refresh) { AgroBrain.getStats(ctx) }
        val driveAutoSyncError = remember(refresh) {
            (ctx.prefs().getString("brain_drive_last_error", "") ?: "").takeIf { it.isNotBlank() }
                ?: (ctx.prefs().getString("brain_drive_rest_last_error", "") ?: "")
        }
        val entries = remember(refresh, searchQuery) {
            if (searchQuery.isBlank()) AgroBrain.getEntries(ctx).take(25)
            else AgroBrain.searchLocal(ctx, searchQuery, 25)
        }
        val alerts = remember(refresh) { AgroBrain.getAlerts(ctx) }

        val createDriveLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    val (permissionSaved, permissionMessage) = AgroBrain.persistDrivePermission(ctx, uri)
                    if (!permissionSaved) {
                        busy = false; statusError = true; statusMsg = permissionMessage; refresh++
                        return@launch
                    }
                    val (ok, msg) = AgroBrain.writeToUri(ctx, uri)
                    busy = false; statusError = !ok; statusMsg = msg; refresh++; onChanged()
                }
            }
        }

        val openDriveLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    val (permissionSaved, permissionMessage) = AgroBrain.persistDrivePermission(ctx, uri)
                    if (!permissionSaved) {
                        busy = false; statusError = true; statusMsg = permissionMessage; refresh++
                        return@launch
                    }
                    val (ok, msg) = AgroBrain.readAndMergeFromUri(ctx, uri)
                    busy = false; statusError = !ok; statusMsg = msg; refresh++; onChanged()
                }
            }
        }

        fun syncDriveWithToken(token: String) {
            scope.launch {
                val (ok, message) = syncDirectDriveNow(ctx, token)
                busy = false
                statusError = !ok
                statusMsg = message
                refresh++
                onChanged()
            }
        }

        val driveAuthorizationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                try {
                    val authorization = Identity.getAuthorizationClient(ctx)
                        .getAuthorizationResultFromIntent(result.data!!)
                    val token = authorization.accessToken
                    if (token.isNullOrBlank()) {
                        busy = false
                        statusError = true
                        statusMsg = tr("لم يُصدر Google رمز وصول للمزامنة.", "Google did not issue an access token.")
                    } else {
                        syncDriveWithToken(token)
                    }
                } catch (e: Exception) {
                    busy = false
                    statusError = true
                    statusMsg = tr(
                        "تعذّر إكمال تفويض Drive: ${e.localizedMessage ?: e.javaClass.simpleName}",
                        "Could not complete Drive authorization: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    )
                }
            } else {
                busy = false
                statusError = true
                statusMsg = tr("تم إلغاء إذن Google Drive.", "Google Drive authorization was cancelled.")
            }
        }

        fun authorizeAndSyncDrive() {
            busy = true
            statusMsg = ""
            Identity.getAuthorizationClient(ctx)
                .authorize(driveAuthorizationRequest())
                .addOnSuccessListener { authorization ->
                    if (authorization.hasResolution()) {
                        val pendingIntent = authorization.pendingIntent
                        if (pendingIntent == null) {
                            busy = false
                            statusError = true
                            statusMsg = tr("لم يُرجع Google خطوة التفويض المطلوبة.", "Google did not return the required authorization step.")
                        } else {
                            driveAuthorizationLauncher.launch(
                                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                            )
                        }
                    } else {
                        val token = authorization.accessToken
                        if (token.isNullOrBlank()) {
                            busy = false
                            statusError = true
                            statusMsg = tr("لم يُصدر Google رمز وصول للمزامنة.", "Google did not issue an access token.")
                        } else {
                            syncDriveWithToken(token)
                        }
                    }
                }
                .addOnFailureListener { error ->
                    busy = false
                    statusError = true
                    statusMsg = tr(
                        "تعذّر الاتصال بحساب Google: ${error.localizedMessage ?: error.javaClass.simpleName}",
                        "Could not authorize Google Drive: ${error.localizedMessage ?: error.javaClass.simpleName}"
                    )
                }
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\uD83E\uDDE0 عقل التطبيق ورادار الأمراض", "\uD83E\uDDE0 AgroBrain & Outbreaks")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                tr("الخبرات المحفوظة: ${stats.entriesCount} | تنبيهات وقائية: ${stats.alertsCount}",
                                    "Learned: ${stats.entriesCount} | Alerts: ${stats.alertsCount}"),
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                tr("آخر حفظ Drive: ${AgroBrain.formatTime(stats.lastDriveSync)} | آخر سيرفر: ${AgroBrain.formatTime(stats.lastServerSync)}",
                                    "Drive: ${AgroBrain.formatTime(stats.lastDriveSync)} | Server: ${AgroBrain.formatTime(stats.lastServerSync)}"),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (driveAutoSyncError.isNotBlank()) {
                                Text(
                                    tr("تعذر آخر مزامنة تلقائية: $driveAutoSyncError", "Automatic Drive sync needs attention: $driveAutoSyncError"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(tab == 0, { tab = 0 }, { Text(tr("الخبرات (أوفلاين)", "Memory")) })
                        FilterChip(tab == 1, { tab = 1 }, { Text(tr("رادار الأمراض", "Outbreaks")) })
                        FilterChip(tab == 2, { tab = 2 }, { Text(tr("Drive والسيرفر", "Drive / Sync")) })
                    }

                    if (statusMsg.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = (if (statusError) MaterialTheme.colorScheme.error else Color(0xFF1B5E3F)).copy(alpha = 0.14f))) {
                            Text(statusMsg, Modifier.padding(8.dp), color = if (statusError) MaterialTheme.colorScheme.error else Color(0xFF4ADE80), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    when (tab) {
                        0 -> {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text(tr("ابحث أوفلاين (مثال: سواد المانجا / نعناع)", "Offline search")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (entries.isEmpty()) {
                                Text(
                                    tr("العقل لسه بيتعلم — كل صورة تحللها بالكاميرا أو حالة تضيفها هتتحفظ هنا أوتوماتيك.",
                                        "Brain is learning — every AI scan or manual note is saved here."),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                entries.forEach { e ->
                                    OutlinedCard(Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("${e.crop} — ${e.disease}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                                if (e.symptoms.isNotBlank()) Text(
                                                    tr("الأعراض: ${e.symptoms}", "Symptoms: ${e.symptoms}"),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (e.visualSymptoms.isNotBlank()) Text(
                                                    tr("الأعراض المرئية: ${e.visualSymptoms}", "Visual symptoms: ${e.visualSymptoms}"),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(e.treatment, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    tr(
                                                        "التاريخ: ${AgroBrain.formatTime(e.ts)} • المصدر: ${e.source}${if (e.provider.isNotBlank()) " (${e.provider})" else ""}",
                                                        "Date: ${AgroBrain.formatTime(e.ts)} • Source: ${e.source}${if (e.provider.isNotBlank()) " (${e.provider})" else ""}"
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            IconButton(onClick = { AgroBrain.deleteEntry(ctx, e.id); refresh++; onChanged() }, modifier = Modifier.size(30.dp)) {
                                                Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text(tr("إضافة خبرة يدوياً للعقل:", "Add manual lesson:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(addCrop, { addCrop = it }, label = { Text(tr("المحصول / الشجرة", "Crop / Tree")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(addDisease, { addDisease = it }, label = { Text(tr("المرض أو العرض", "Disease / Symptom")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(addTreatment, { addTreatment = it }, label = { Text(tr("العلاج أو الملاحظة", "Treatment / Note")) }, modifier = Modifier.fillMaxWidth())
                            Button(
                                enabled = addCrop.isNotBlank() && addTreatment.isNotBlank(),
                                onClick = {
                                    AgroBrain.addEntry(ctx, BrainEntry(UUID.randomUUID().toString(), addCrop.trim(), addDisease.trim().ifBlank { "ملاحظة ميدانية" }, addDisease.trim(), addTreatment.trim(), "", "manual", "", System.currentTimeMillis()))
                                    addCrop = ""; addDisease = ""; addTreatment = ""
                                    statusError = false; statusMsg = tr("تم الحفظ في عقل التطبيق ✅", "Saved to AgroBrain ✅")
                                    scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                                    refresh++; onChanged()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(tr("حفظ الخبرة", "Save Lesson")) }
                        }

                        1 -> {
                            val month = today.get(Calendar.MONTH) + 1
                            Text(
                                tr("التنبيهات المحفوظة هنا مرتبطة بمصدر رسمي وبالأرض الحالية. أفكار الذكاء الاصطناعي تظل غير موثقة ولا تتحول إلى بلاغ.",
                                    "Saved alerts require an official source and belong to the active plot. AI ideas remain unverified and are never saved as reports."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val nearbyReports = AgroBrain.getManualReports(ctx).filter { it.area.isNotBlank() }
                            if (nearbyReports.isNotEmpty()) {
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(tr("رادار بلاغات المناطق المجاورة", "Nearby-area report radar"), fontWeight = FontWeight.Bold)
                                        nearbyReports.groupBy { it.area }
                                            .toList()
                                            .sortedByDescending { it.second.size }
                                            .forEach { (area, reports) ->
                                                Text(
                                                    tr("$area • ${reports.size} بلاغ", "$area • ${reports.size} report(s)"),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        Text(
                                            tr("بلاغات المزارعين يدوية وليست رصداً رسمياً أو تحققاً من الإصابة.",
                                                "Farmer-submitted reports are not official or independently verified."),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Button(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    busy = true; statusMsg = ""
                                    val temp = prefs().getString("w_temp", "") ?: ""
                                    val locationContext = ctx.farmLocationOrLegacy().aiRegionalContext(true)
                                    val prompt = "أنت مساعد لاستكشاف الحقل، لا مصدر رصد رسمي. $locationContext الشهر: $month، الحرارة: ${temp}°C. " +
                                        "اقترح حتى 4 موضوعات موسمية عامة يمكن للمزارع فحصها بصرياً. لا تدّعِ وجود تفشٍ حالي أو مؤكد، ولا تذكر مبيداً أو دواءً أو جرعة. " +
                                        "اكتب كل موضوع كسطر قصير مع علامة واضحة أنه احتمال يحتاج فحصاً ميدانياً."
                                    scope.launch {
                                        val res = AiRouter.askText(ctx, prompt)
                                        busy = false
                                        if (res.ok) {
                                            aiRadarDraft = res.text.trim()
                                            statusError = false
                                            statusMsg = tr("أفكار استكشافية غير موثقة من ${res.providerUsed}؛ لم تُحفظ كتنبيهات.", "Unverified scouting ideas from ${res.providerUsed}; nothing was saved as an alert.")
                                        } else {
                                            statusError = true; statusMsg = res.error
                                        }
                                    }
                                }
                            ) { Text(if (busy) tr("جارٍ إعداد أفكار للفحص...", "Preparing scouting ideas...") else tr("\uD83D\uDD0D أفكار فحص موسمية (غير موثقة)", "\uD83D\uDD0D Seasonal scouting ideas (unverified)")) }

                            if (aiRadarDraft.isNotBlank()) {
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            tr("أفكار للفحص فقط — ليست بلاغات أو تشخيصاً مؤكداً", "Scouting only — not reports or confirmed diagnoses"),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        Text(aiRadarDraft, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }

                            alerts.forEach { a ->
                                OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.6f))) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            val isNew = a.source == "ai" &&
                                                System.currentTimeMillis() - a.ts <= TimeUnit.DAYS.toMillis(14)
                                            Text(
                                                "\u26a0\ufe0f ${a.crop} — ${a.title}${if (isNew) tr(" (جديد)", " (NEW)") else ""}",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFFD97706)
                                            )
                                            if (a.area.isNotBlank()) Text(
                                                tr("المنطقة: ${a.area}", "Area: ${a.area}"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.labelSmall)
                                            Text(tr("الوقاية: ${a.prevention}", "Prevention: ${a.prevention}"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        IconButton(onClick = { AgroBrain.deleteAlert(ctx, a.id); refresh++; onChanged() }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                            Text(tr("إضافة بلاغ من الحقل أو المنطقة المجاورة:", "Add a farm or nearby-area report:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(alertCrop, { alertCrop = it }, label = { Text(tr("المحصول (أو «عام»)", "Crop (or 'عام')")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(alertTitle, { alertTitle = it }, label = { Text(tr("الظاهرة (مثال: تساقط يوسفي مفاجئ)", "Issue")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            var alertArea by remember { mutableStateOf(tr("العاشر من رمضان / الشرقية", "10th of Ramadan / Sharqia")) }
                            OutlinedTextField(alertArea, { alertArea = it }, label = { Text(tr("القرية أو المنطقة (لبلاغات الجيران)", "Village or area (for nearby reports)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(alertPrev, { alertPrev = it }, label = { Text(tr("الإجراء الوقائي المقترح", "Preventive action")) }, modifier = Modifier.fillMaxWidth())
                            Button(
                                enabled = alertTitle.isNotBlank() && alertPrev.isNotBlank(),
                                onClick = {
                                    AgroBrain.addAlert(ctx, OutbreakAlert(UUID.randomUUID().toString(), alertCrop.trim().ifBlank { "عام" }, alertTitle.trim(), month, tr("بلاغ ميداني مسجل يدوياً — للوقاية.", "Manual field alert."), alertPrev.trim(), "manual", System.currentTimeMillis(), alertArea.trim()))
                                    alertTitle = ""; alertPrev = ""
                                    scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                                    statusError = false; statusMsg = tr("تم حفظ التنبيه الوقائي ✅", "Alert saved ✅")
                                    refresh++; onChanged()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(tr("إضافة تنبيه وقائي", "Add Alert")) }
                        }

                        2 -> {
                            Text(tr("1) مزامنة Google Drive المباشرة (اختيارية):", "1) Direct Google Drive sync (optional):"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            Text(
                                tr("تستخدم صلاحية drive.file المحدودة لإنشاء ملف AgroPlan_Brain_Memory.json ودمجه ومزامنته تلقائياً يومياً. يلزم إعداد OAuth في Google Cloud مرة واحدة.",
                                    "Uses the limited drive.file scope to create, merge, and sync AgroPlan_Brain_Memory.json daily. One-time Google Cloud OAuth setup is required."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { authorizeAndSyncDrive() }) {
                                Text(if (busy) tr("جارٍ التفويض والمزامنة...", "Authorizing and syncing...") else tr("حفظ ومزامنة آخر تحديث الآن", "Save and sync latest update now"))
                            }
                            HorizontalDivider()
                            Text(tr("2) النسخ الاحتياطي عبر مدير الملفات (SAF):", "2) File-picker backup (SAF):"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            Text(
                                tr("اختار Google Drive من مدير الملفات واعمل فولدر باسم AgroPlan_Brain واحفظ فيه ملف agro_brain_v1.json.",
                                    "Pick Google Drive in the file picker, create folder AgroPlan_Brain, and save agro_brain_v1.json."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { createDriveLauncher.launch("agro_brain_v1.json") }) {
                                Text(tr("\uD83D\uDCC2 إنشاء / ربط ملف جديد على Drive", "\uD83D\uDCC2 Create / Link Drive File"))
                            }
                            OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { openDriveLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                                Text(tr("\uD83D\uDCE5 فتح / استرجاع عقل من Drive", "\uD83D\uDCE5 Restore & Merge from Drive"))
                            }
                            if (stats.driveLinked) {
                                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                                    busy = true
                                    scope.launch {
                                        val (ok, msg) = AgroBrain.writeToUri(ctx, Uri.parse(AgroBrain.getDriveUri(ctx)))
                                        busy = false; statusError = !ok; statusMsg = msg; refresh++; onChanged()
                                    }
                                }) { Text(tr("\u2601\ufe0f تحديث ملف Drive الآن", "\u2601\ufe0f Sync Drive Now")) }
                            }
                            HorizontalDivider()
                            Text(tr("3) سيرفر مشترك لكل الموبايلات (اختياري):", "3) Multi-phone Shared Server (Optional):"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(syncUrl, { syncUrl = it }, label = { Text("HTTPS Sync URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(syncToken, { syncToken = it }, label = { Text(tr("رمز الحماية (اختياري)", "Bearer Token (optional)")) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                                AgroBrain.saveSyncConfig(ctx, syncUrl, syncToken)
                                busy = true
                                scope.launch {
                                    val (ok, msg) = AgroBrain.syncWithServer(ctx)
                                    busy = false; statusError = !ok; statusMsg = msg; refresh++; onChanged()
                                }
                            }) { Text(if (busy) tr("جارٍ المزامنة...", "Syncing...") else tr("\uD83D\uDD04 حفظ ومزامنة مع السيرفر", "\uD83D\uDD04 Save & Sync Server")) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) } }
        )
    }

    @Composable
    private fun AiSettingsDialog(onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val savedKeys = remember { mutableStateListOf<SavedAiProvider>() }
        val keyHealth = remember { mutableStateMapOf<String, AiRouter.KeyHealth>() }
        var keyInput by remember { mutableStateOf("") }
        var endpointInput by remember { mutableStateOf("") }
        var formError by remember { mutableStateOf("") }
        var checkingId by remember { mutableStateOf<String?>(null) }
        var showDailyLimit by remember { mutableStateOf(false) }
        var dailyLimitText by remember { mutableStateOf(AiRouter.getDailyLimit(ctx).toString()) }

        val used = AiRouter.getTodayUsage(ctx)
        val limit = dailyLimitText.toIntOrNull()?.coerceAtLeast(5) ?: AiRouter.getDailyLimit(ctx)
        val ratio = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)

        LaunchedEffect(Unit) {
            savedKeys.addAll(AiProviderStore.list(ctx))
            checkingId = "all"
            AiRouter.checkAllKeys(ctx).forEach { health ->
                health.keyId?.let { keyHealth[it] = health }
            }
            checkingId = null
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\uD83E\uDD16 إعدادات الذكاء الاصطناعي", "\uD83E\uDD16 AI Hub Settings")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                tr("استخدام اليوم: $used / $limit طلب", "Today's usage: $used / $limit"),
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium
                            )
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                                color = if (ratio >= 0.8f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = {
                            keyInput = it
                            formError = ""
                            if (AiProviderDetection.detect(it) != null) endpointInput = ""
                        },
                        label = { Text(tr("مفتاح API", "API key")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val recognizedType = AiProviderDetection.detect(keyInput)
                    val needsCustomEndpoint = keyInput.isNotBlank() && recognizedType == null
                    if (needsCustomEndpoint) {
                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it; formError = "" },
                            label = { Text(tr("رابط الخدمة (OpenAI-compatible)", "Service endpoint (OpenAI-compatible)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    val detectedType = AiProviderDetection.detect(keyInput, endpointInput)
                    if (detectedType != null) {
                        Text(
                            tr("المزود المكتشف: ${detectedType.displayName}", "Detected provider: ${detectedType.displayName}"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (formError.isNotBlank()) {
                        Text(formError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        enabled = detectedType != null && checkingId == null,
                        onClick = {
                            val config = try {
                                AiProviderStore.save(ctx, keyInput, endpointInput)
                            } catch (e: IllegalArgumentException) {
                                formError = e.message ?: tr("راجع رابط الخدمة.", "Check the service endpoint.")
                                null
                            }
                            if (config != null) {
                                savedKeys.add(0, config)
                                AiRouter.setSelected(ctx, config.type.id)
                                keyInput = ""
                                endpointInput = ""
                                formError = ""
                                checkingId = config.id
                                scope.launch {
                                    keyHealth[config.id] = AiRouter.checkSavedKeyHealth(ctx, config)
                                    checkingId = null
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (checkingId != null) tr("جارٍ الفحص...", "Checking...")
                            else tr("\uD83E\uDE7A فحص وحفظ", "\uD83E\uDE7A Save & Test")
                        )
                    }

                    if (savedKeys.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            savedKeys.forEach { entry ->
                                val h = keyHealth[entry.id]
                                val isChecking = checkingId == "all" || checkingId == entry.id
                                val bg = when (h?.state) {
                                    AiRouter.KeyState.OK -> Color(0xFF198754).copy(alpha = 0.16f)
                                    AiRouter.KeyState.BUSY -> Color(0xFFE68A00).copy(alpha = 0.18f)
                                    AiRouter.KeyState.EXPIRED, AiRouter.KeyState.NETWORK -> Color(0xFFC93B3B).copy(alpha = 0.16f)
                                    AiRouter.KeyState.EMPTY, null -> Color.Gray.copy(alpha = 0.14f)
                                }
                                Surface(shape = RoundedCornerShape(10.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                        Text("${entry.label} • ${entry.type.displayName}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            if (isChecking) tr("جارٍ فحص المفتاح...", "Checking key...")
                                            else h?.let { "${it.label}: ${it.detail}" } ?: tr("لم يتم فحص المفتاح بعد", "Key has not been checked yet"),
                                            color = when (h?.state) {
                                                AiRouter.KeyState.OK -> Color(0xFF147642)
                                                AiRouter.KeyState.BUSY -> Color(0xFF9A5700)
                                                AiRouter.KeyState.EXPIRED, AiRouter.KeyState.NETWORK -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(
                                                enabled = checkingId == null,
                                                onClick = {
                                                    checkingId = entry.id
                                                    scope.launch {
                                                        keyHealth[entry.id] = AiRouter.checkSavedKeyHealth(ctx, entry)
                                                        checkingId = null
                                                    }
                                                }
                                            ) { Text(tr("إعادة فحص", "Re-check")) }
                                            TextButton(onClick = {
                                                AiProviderStore.delete(ctx, entry.id)
                                                savedKeys.remove(entry)
                                                keyHealth.remove(entry.id)
                                            }) { Text(tr("حذف", "Delete"), color = MaterialTheme.colorScheme.error) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(onClick = { showDailyLimit = !showDailyLimit }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("حد التنبيه اليومي ${if (showDailyLimit) "▲" else "▼"}", "Daily warning limit ${if (showDailyLimit) "▲" else "▼"}"))
                    }
                    AnimatedVisibility(showDailyLimit) {
                        OutlinedTextField(
                            value = dailyLimitText,
                            onValueChange = {
                                dailyLimitText = it.filter(Char::isDigit)
                                dailyLimitText.toIntOrNull()?.takeIf { value -> value >= 5 }
                                    ?.let { value -> AiRouter.setDailyLimit(ctx, value) }
                            },
                            label = { Text(tr("عدد الطلبات", "Request count")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider()
                    val temp = prefs().getString("w_temp", "") ?: ""
                    val wind = prefs().getString("w_wind", "") ?: ""
                    val month = today.get(Calendar.MONTH) + 1
                    AiExternalShareRow(
                        promptText = "أنت مهندس زراعي. ${farmLocationOrLegacy().aiRegionalContext(lang() == "ar")} شهر $month، حرارة ${temp}°C، رياح ${wind} كم/س. سؤالي عن المزرعة:"
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    dailyLimitText.toIntOrNull()?.let { AiRouter.setDailyLimit(ctx, it) }
                    onDismiss()
                }) { Text(tr("تم", "Done")) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Cancel")) } }
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SeasonalSheet(onBrainUpdated: () -> Unit, onCropAdded: () -> Unit, onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val ar = lang() == "ar"
        val currentMonth = today.get(Calendar.MONTH) + 1
        val daysToMarch = remember { daysUntilNextMarch() }

        var tab by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var refreshTick by remember { mutableIntStateOf(0) }

        var forecastMonth by remember { mutableIntStateOf(currentMonth) }
        var beforeMarchOnly by remember { mutableStateOf(true) }
        var forecastBusy by remember { mutableStateOf(false) }
        var forecastErr by remember { mutableStateOf("") }
        val savedForecast = remember(refreshTick) { AgroBrain.getMarketForecast(ctx) }

        var adviceBusyId by remember { mutableStateOf<String?>(null) }
        var adviceMapText: Map<String, String> by remember { mutableStateOf(emptyMap<String, String>()) }

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    tr("\uD83C\uDF31 محاصيل مصر (شتوي + صيفي) والموز", "\uD83C\uDF31 Egypt Crops & Banana Plan"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E3F).copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, Color(0xFF3DA35D).copy(alpha = 0.4f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr("\uD83D\uDCC8 توقّع أعلى زرعة ربحية عند الجمع (العرض والطلب)", "\uD83D\uDCC8 AI Harvest-Month Profit Forecast"),
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(currentMonth, ((currentMonth % 12) + 1), 1, 3, 5, 9).distinct().forEach { m ->
                                FilterChip(forecastMonth == m, { forecastMonth = m }, { Text(tr("زراعة شهر $m", "Plant M$m")) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(beforeMarchOnly, { beforeMarchOnly = it })
                            Text(tr("يفضّل محاصيل تخلص قبل غرس الموز (مارس)", "Prefer crops finishing before March banana"), style = MaterialTheme.typography.labelSmall)
                        }
                        Button(
                            enabled = !forecastBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                forecastBusy = true; forecastErr = ""
                                val ledgerInfo = compactLedgerSummary()
                                val learningInfo = FarmLearningStore.plotContext(ctx)
                                val locationContext = ctx.farmLocationOrLegacy().aiRegionalContext(true)
                                val bananaNote = if (beforeMarchOnly) "ملاحظة مهمة: الأرض هتتجهز لغرس الموز في مارس، فالأفضل ترشيحات سريعة تخلص قبل مارس." else ""
                                val prompt = "أنت خبير اقتصاد زراعي مصري. $locationContext التربة ومصدر المياه يحددهما المزارع؛ لا تفترض نوعاً غير مسجل. أخطط للزراعة في شهر $forecastMonth. $bananaNote " +
                                    "قيّم المحاصيل بناءً على شهر الحصاد المتوقع لكل محصول (وليس سعر اليوم) باستخدام: " +
                                    "1) حجم إقبال المزارعين ومبيعات البذور. 2) الفجوة الموسمية. 3) التخزين والتصدير. 4) تكلفة المدخلات. 5) مخاطر الطقس. " +
                                    (if (ledgerInfo.isNotBlank()) "سجل مبيعاتي/مصروفاتي الحقيقي: $ledgerInfo. " else "") +
                                    (if (learningInfo.isNotBlank()) "نتائج المتابعة الزراعية السابقة: $learningInfo. " else "") +
                                    "أعد JSON فقط بالشكل {\"recommendations\":[{\"name\":\"\",\"harvestMonth\":\"\",\"cycleDays\":\"\",\"inputCost\":\"\",\"weatherRisk\":\"\",\"reason\":\"\",\"warning\":\"\"}]}. " +
                                    "رشّح حتى 3 محاصيل. لا تخترع أرقام أسعار أو تكاليف؛ اترك الحقول غير المعروفة فارغة، واذكر أن التوقع إرشادي."
                                scope.launch {
                                    val res = AiRouter.askText(ctx, prompt)
                                    forecastBusy = false
                                    if (res.ok) {
                                        AgroBrain.saveMarketForecast(ctx, forecastMonth, res.text)
                                        AgroBrain.tryAutoSyncDrive(ctx)
                                        refreshTick++; onBrainUpdated()
                                    } else {
                                        forecastErr = res.error
                                    }
                                }
                            }
                        ) {
                            Text(if (forecastBusy) tr("جارٍ حساب السوق...", "Forecasting...") else tr("\u2728 رشّح أفضل زرعة ربحية", "\u2728 Forecast Best Crop"))
                        }
                        if (forecastErr.isNotBlank()) Text(forecastErr, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        if (savedForecast != null) {
                            Text(
                                tr("آخر توقع (زراعة شهر ${savedForecast.first} — ${AgroBrain.formatTime(savedForecast.third)}):", "Last forecast:"),
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary
                            )
                            CropRecommendationDeck(savedForecast.second, ar)
                        }
                    }
                }

                SegmentedBar(
                    labels = listOf(tr("الشتاء", "Winter"), tr("الصيف", "Summer")),
                    selectedIndex = tab,
                    onSelect = { tab = it; query = "" }
                )

                if (tab == 0 || tab == 1) {
                    val seasonKey = if (tab == 0) "winter" else "summer"
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(tr("ابحث في المحاصيل...", "Search crops...")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val qNorm = AgroBrain.normalizeAr(query)
                    val filteredCrops = egyptSeasonalCrops.filter { fc ->
                        fc.season == seasonKey && (
                            qNorm.isBlank() ||
                                AgroBrain.normalizeAr(fc.ar).contains(qNorm) ||
                                AgroBrain.normalizeAr(fc.en).contains(qNorm)
                            )
                    }
                    key(refreshTick, seasonKey, query) {
                        filteredCrops.forEach { fc ->
                            val startKey = "fast_start_${fc.id}"
                            val startTs = prefs().getLong(startKey, 0L)
                            val elapsed = if (startTs > 0L) TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - startTs).coerceAtLeast(0L)).toInt() else 0
                            val remaining = (fc.days - elapsed).coerceAtLeast(0)
                            val progress = if (startTs > 0L) (elapsed.toFloat() / fc.days.toFloat()).coerceIn(0f, 1f) else 0f
                            val expectedHarvestM = harvestMonthFrom(currentMonth, fc.days)
                            val fitsBeforeMarch = fc.season == "winter" && fc.days <= daysToMarch
                            val inlineAdvice: String? = adviceMapText[fc.id] ?: AgroBrain.getCropAdvice(ctx, "crop_${fc.id}")?.first
                            val alreadyAdded = remember(refreshTick, fc.id) {
                                loadCustomCrops().any { it.optString("id") == "seasonal_${fc.id}" }
                            }

                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            AgroGlyph(agroGlyphTypeFromLegacy(fc.icon), iconSize = 28.dp)
                                            Text(if (ar) fc.ar else fc.en, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                        }
                                        Text(tr("~${digits(fc.days.toString(), ar)} يوم", "~${fc.days} d"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(
                                        tr("الجمع المتوقع: شهر ${digits(expectedHarvestM.toString(), ar)}${if (fitsBeforeMarch) " ✅ (قبل مارس)" else ""}",
                                            "Est. harvest month $expectedHarvestM"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (fitsBeforeMarch) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(if (ar) fc.tipAr else fc.tipEn, style = MaterialTheme.typography.bodySmall)

                                    if (startTs > 0L) {
                                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                                        Text(tr("المرحلة: ${cropStage(elapsed, fc.days, true)}", "Stage: ${cropStage(elapsed, fc.days, false)}"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                if (remaining == 0) tr("\u2705 جاهز للجمع!", "\u2705 Ready!")
                                                else tr("يوم $elapsed من ${fc.days} (فاضل $remaining)", "Day $elapsed / ${fc.days}"),
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                            TextButton(onClick = { prefs().edit().remove(startKey).apply(); refreshTick++ }) { Text(tr("تصفير", "Reset")) }
                                        }
                                    } else {
                                        Button(onClick = { prefs().edit().putLong(startKey, System.currentTimeMillis()).apply(); refreshTick++ }, modifier = Modifier.fillMaxWidth()) {
                                            Text(tr("بدء الزراعة اليوم", "Start Today"))
                                        }
                                    }

                                    OutlinedButton(
                                        enabled = !alreadyAdded,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            if (!alreadyAdded) {
                                                saveCustomCrop(
                                                    makeSeasonalCropPlan(
                                                        fc,
                                                        ar,
                                                        currentMonth,
                                                        CropPlanLibrary.spacing(ctx, fc.id)
                                                    )
                                                )
                                                if (startTs == 0L) prefs().edit().putLong(startKey, System.currentTimeMillis()).apply()
                                                onCropAdded()
                                                refreshTick++
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (alreadyAdded) tr("مضاف للرئيسية مع خطة متابعة", "Added to Home with a care plan")
                                            else tr("إضافة للرئيسية مع الخطة الكاملة", "Add to Home with full plan")
                                        )
                                    }

                                    OutlinedButton(
                                        enabled = adviceBusyId != fc.id,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            adviceBusyId = fc.id
                                            val temp = prefs().getString("w_temp", "") ?: ""
                                            val stageStr = if (startTs > 0L) "يوم $elapsed (${cropStage(elapsed, fc.days, true)})" else "تجهيز قبل الزراعة"
                                            val locationContext = ctx.farmLocationOrLegacy().aiRegionalContext(true)
                                            val prompt = "نصيحة مختصرة (3 سطور) لمحصول ${fc.ar}. $locationContext الحالة: $stageStr. شهر $currentMonth. حرارة: ${temp}°C."
                                            scope.launch {
                                                val res = AiRouter.askText(ctx, prompt)
                                                adviceBusyId = null
                                                if (res.ok) {
                                                    AgroBrain.saveCropAdvice(ctx, "crop_${fc.id}", res.text)
                                                    AgroBrain.recordAiConsultation(ctx, fc.ar, stageStr, res.text, res.providerUsed)
                                                    adviceMapText = adviceMapText + (fc.id to res.text)
                                                    AgroBrain.tryAutoSyncDrive(ctx)
                                                    onBrainUpdated()
                                                } else {
                                                    val fallback = AgroBrain.findOfflineAdvice(ctx, fc.ar, stageStr, ar)
                                                        ?: AgroBrain.getCropAdvice(ctx, "crop_${fc.id}")?.first
                                                        ?: res.error
                                                    adviceMapText = adviceMapText + (fc.id to fallback)
                                                }
                                            }
                                        }
                                    ) {
                                        Text(if (adviceBusyId == fc.id) tr("جارٍ التوصية...", "Asking AI...") else tr("\u2728 استشارة ري/رعاية بالـ AI", "\u2728 AI Care Tip"))
                                    }
                                    if (!inlineAdvice.isNullOrBlank()) {
                                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))) {
                                            Text(inlineAdvice.orEmpty(), Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val doneWeeks = bananaPlantingWeeks.count { prefs().getBoolean("banana_w_${it.week}", false) }
                    Text(tr("جدول تجهيز وزراعة الموز (8 أسابيع — هدف مارس):", "Banana prep (8 weeks):"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(progress = { doneWeeks.toFloat() / bananaPlantingWeeks.size.toFloat() }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                    key(refreshTick) {
                        bananaPlantingWeeks.forEach { bw ->
                            val wKey = "banana_w_${bw.week}"
                            val checked = prefs().getBoolean(wKey, false)
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { prefs().edit().putBoolean(wKey, !checked).apply(); refreshTick++ },
                                colors = CardDefaults.cardColors(containerColor = if (checked) Color(0xFF1B5E3F).copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Checkbox(checked = checked, onCheckedChange = { prefs().edit().putBoolean(wKey, it).apply(); refreshTick++ })
                                    Column(Modifier.weight(1f)) {
                                        Text(tr("أسبوع ${bw.week}: ${bw.arTitle}", "Week ${bw.week}: ${bw.enTitle}"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        Text(if (ar) bw.arDesc else bw.enDesc, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("إغلاق", "Close")) }
            }
        }
    }

    @Composable
    private fun SmartScannerDialog(onBrainUpdated: () -> Unit, onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val maxTreePhotos = 8
        var mode by rememberSaveable { mutableIntStateOf(0) }
        var treeCheckMode by remember { mutableIntStateOf(0) }
        var activeSlot by rememberSaveable { mutableIntStateOf(0) }
        var userNote by remember { mutableStateOf("") }

        val bottlePhotos = remember { mutableStateListOf<Bitmap?>(null, null, null) }
        val treePhotos = remember { mutableStateListOf<Bitmap>() }
        val bottlePhotoPaths = rememberSaveable(saver = photoPathSaver) {
            mutableStateListOf("", "", "")
        }
        val treePhotoPaths = rememberSaveable(saver = photoPathSaver) {
            mutableStateListOf<String>()
        }
        val photosToSend = when (mode) {
            0 -> bottlePhotos.filterNotNull()
            1 -> treePhotos.toList()
            else -> emptyList()
        }
        var focusedPhotoPoint by remember { mutableStateOf<NormalizedImagePoint?>(null) }

        var aiBusy by remember { mutableStateOf(false) }
        var aiAnswer by remember { mutableStateOf("") }
        var aiProvider by remember { mutableStateOf("") }
        var aiError by remember { mutableStateOf("") }
        var offlineMatches: List<BrainEntry> by remember { mutableStateOf(emptyList<BrainEntry>()) }
        var structuredDiagnosis by remember { mutableStateOf<StructuredDiagnosis?>(null) }
        var selectedFindingIndex by remember { mutableIntStateOf(0) }
        var showCorrectionDialog by remember { mutableStateOf(false) }
        var correctionCrop by remember { mutableStateOf("") }
        var correctionDisease by remember { mutableStateOf("") }
        var correctionTreatment by remember { mutableStateOf("") }
        var correctionStatus by remember { mutableStateOf("") }
        var logRefresh by remember { mutableIntStateOf(0) }
        var captureFilePath by rememberSaveable { mutableStateOf<String?>(null) }
        var showCameraXCapture by rememberSaveable { mutableStateOf(false) }
        var showClearHistoryConfirm by remember { mutableStateOf(false) }
        var historyStatus by remember { mutableStateOf("") }
        var historyStatusError by remember { mutableStateOf(false) }

        LaunchedEffect(bottlePhotoPaths.toList(), treePhotoPaths.toList()) {
            bottlePhotoPaths.forEachIndexed { index, path ->
                if (path.isNotBlank() && bottlePhotos[index] == null) {
                    val restored = decodeSampledBitmap(ctx, Uri.fromFile(File(path)))
                    if (restored.bitmap != null) {
                        bottlePhotos[index] = restored.bitmap
                    } else {
                        bottlePhotoPaths[index] = ""
                        aiError = restored.error
                    }
                }
            }
            while (treePhotos.size < treePhotoPaths.size) {
                val path = treePhotoPaths[treePhotos.size]
                val restored = decodeSampledBitmap(ctx, Uri.fromFile(File(path)))
                if (restored.bitmap != null) {
                    treePhotos.add(restored.bitmap)
                } else {
                    treePhotoPaths.removeAt(treePhotos.size)
                    aiError = restored.error
                }
            }
        }

        fun launchCameraCapture() {
            try {
                val dir = File(ctx.filesDir, "camera_captures")
                if (!dir.exists() && !dir.mkdirs()) throw IOException("تعذر إنشاء مجلد الصور الداخلي")
                val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
                captureFilePath = file.absolutePath
                showCameraXCapture = true
            } catch (e: Exception) {
                captureFilePath?.let { File(it).delete() }
                captureFilePath = null
                aiError = tr(
                    "تعذر تجهيز الكاميرا: ${e.localizedMessage ?: e.javaClass.simpleName}. جرّب المعرض.",
                    "Could not prepare the camera: ${e.localizedMessage ?: e.javaClass.simpleName}. Try the gallery."
                )
            }
        }

        fun acceptCameraCapture(file: File) {
            val decoded = decodeSampledBitmap(ctx, Uri.fromFile(file))
            val bitmap = decoded.bitmap
            if (bitmap == null) {
                aiError = decoded.error
                file.delete()
                captureFilePath = null
                showCameraXCapture = false
                return
            }
            if (mode == 0) {
                bottlePhotos[activeSlot] = bitmap
                bottlePhotoPaths[activeSlot] = decoded.privateFilePath.orEmpty()
            } else if (treePhotos.size < maxTreePhotos) {
                treePhotos.add(bitmap)
                treePhotoPaths.add(decoded.privateFilePath.orEmpty())
            }
            aiAnswer = ""
            aiError = ""
            structuredDiagnosis = null
            offlineMatches = emptyList()
            captureFilePath = null
            showCameraXCapture = false
        }

        val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                launchCameraCapture()
            } else {
                aiError = tr(
                    "إذن الكاميرا مرفوض. اسمح للتطبيق باستخدام الكاميرا من إعدادات الهاتف أو اختر صورة من المعرض.",
                    "Camera permission was denied. Allow it in phone settings or choose a photo from the gallery."
                )
            }
        }

        fun requestCameraCapture() {
            aiError = ""
            if (ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCameraCapture()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        val galleryLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(maxTreePhotos)
        ) { uris ->
            if (uris.isNotEmpty()) {
                var firstError = ""
                if (mode == 0) {
                    val decoded = decodeSampledBitmap(ctx, uris.first())
                    if (decoded.bitmap != null) {
                        bottlePhotos[activeSlot] = decoded.bitmap
                        bottlePhotoPaths[activeSlot] = decoded.privateFilePath.orEmpty()
                    } else {
                        firstError = decoded.error
                    }
                } else {
                    val remaining = maxTreePhotos - treePhotos.size
                    uris.take(remaining.coerceAtLeast(0)).forEach { uri ->
                        val decoded = decodeSampledBitmap(ctx, uri)
                        if (decoded.bitmap != null) {
                            treePhotos.add(decoded.bitmap)
                            treePhotoPaths.add(decoded.privateFilePath.orEmpty())
                        } else if (firstError.isBlank()) {
                            firstError = decoded.error
                        }
                    }
                }
                aiAnswer = ""
                structuredDiagnosis = null
                aiError = firstError
                offlineMatches = emptyList()
            }
        }

        fun runVisionAnalysis() {
            val requestMode = mode
            if (requestMode !in 0..1 || photosToSend.isEmpty() || aiBusy) return
            val requestTreeCheckMode = treeCheckMode
            val requestNote = userNote.trim()
            val requestAr = lang() == "ar"
            val requestPhotos = photosToSend.toList()
            val requestFocusPoint = if (requestMode == 1) focusedPhotoPoint else null
            val requestOriginalPath = if (requestMode == 1) {
                treePhotoPaths.firstOrNull()?.takeIf(String::isNotBlank)
            } else null
            aiBusy = true
            aiAnswer = ""
            structuredDiagnosis = null
            aiError = ""
            offlineMatches = emptyList()
            val noteSuffix = if (requestNote.isNotBlank()) " ملاحظة المستخدم: $requestNote." else ""
            val jsonContract = if (requestMode == 0) {
                if (requestAr) {
                    " أعد JSON صالحاً فقط بالمعلومات المقروءة بوضوح من الملصق. لا تخمّن المادة الفعالة أو الجرعة أو فترة الأمان؛ اتركها فارغة إذا لم تظهر بوضوح."
                } else {
                    " Return only information clearly legible on the product label. Do not guess active ingredient, dosage, or PHI; leave unknown values blank."
                }
            } else if (requestAr) {
                " أعد JSON صالحاً فقط بهذه المفاتيح: crop, diagnosis, symptoms, summary, active_ingredient, no_hazard, findings. " +
                "كل عنصر findings يحتوي label وcategory وx وy وbbox وseverity وconfidence وconfirmed. category واحدة من pest, fungal, bacterial, viral, persistent_wilting, thirst, fertilization, overcrowding, other. " +
                "x وy مركز العلامة من 0 إلى 1، وbbox مصفوفة [left,top,right,bottom] تطوّق الإصابة بالنسبة للصورة الأولى؛ اكتب null للموقع إذا لم تستطع تحديده. " +
                    "لا تذكر دواءً أو مادة فعالة أو جرعة أو فترة أمان أو علاجاً؛ هذه البيانات غير متاحة إلا من مرجع محلي معتمد. إذا لم يظهر خطر واضح اجعل no_hazard=true."
            } else {
                " Return valid JSON only with keys crop, diagnosis, symptoms, summary, active_ingredient, no_hazard, findings. " +
                    "Each finding has label, category, x, y, bbox, severity, confidence, confirmed. category is pest, fungal, bacterial, viral, persistent_wilting, thirst, fertilization, overcrowding, or other. " +
                    "x and y are normalized lesion-center coordinates; bbox is [left,top,right,bottom] from 0..1 around it on the first image. Use null coordinates if unclear. " +
                    "Do not mention medicine, active ingredients, dosage, PHI, or treatment; these are only available from an approved local reference. Set no_hazard=true when no clear hazard is visible."
            }
            val prompt = when {
                requestMode == 0 && requestAr -> "أنت خبير زراعي مصري. مرفق ${requestPhotos.size} صور لعبوة مبيد/دواء زراعي. $noteSuffix وضح اسم المنتج والمادة الفعالة والصلاحية وعلامات الشك ونصيحة آمنة قبل الاستخدام."
                requestMode == 0 -> "You are an Egyptian agricultural product expert. Inspect ${requestPhotos.size} product image(s). ${if (requestNote.isNotBlank()) "Farmer's note: $requestNote." else ""} Identify product, active ingredient, expiry, suspicious signs, and safe handling."
                requestTreeCheckMode == 1 && requestAr -> "أنت خبير أمراض نبات في مصر. مرفق ${requestPhotos.size} صور بعد رشة. $noteSuffix وضح نوع النبات وعلامات التعافي والتقييم."
                requestTreeCheckMode == 1 -> "You are an Egyptian plant-health expert. Inspect ${requestPhotos.size} post-spray image(s). ${if (requestNote.isNotBlank()) "Farmer's note: $requestNote." else ""} Identify the plant, visible recovery signs, and likely outcome."
                requestAr -> "أنت خبير أمراض نبات في مصر. مرفق ${requestPhotos.size} صور لنباتات أو أشجار. $noteSuffix وضح نوع النبات والأعراض والتشخيص المحتمل والعناية الآمنة."
                else -> "You are an Egyptian plant-health expert. Inspect ${requestPhotos.size} crop or tree image(s). ${if (requestNote.isNotBlank()) "Farmer's note: $requestNote." else ""} Describe the plant, symptoms, likely diagnosis, and safe care."
            }
            val regionalPrompt = "${prompt} ${ctx.farmLocationOrLegacy().aiRegionalContext(requestAr)}"
            val learnedPlotContext = FarmLearningStore.plotContext(ctx)
            val promptWithHistory = if (learnedPlotContext.isBlank()) regionalPrompt else
                "$regionalPrompt ${if (requestAr) "ملاحظات محلية مؤكدة من هذه الأرض للمقارنة فقط" else "Confirmed local observations from this plot for comparison only"}: $learnedPlotContext"
            scope.launch {
                val focusedRegion = requestFocusPoint?.let { point ->
                    withContext(Dispatchers.IO) {
                        val focusFinding = DiagnosisFinding(
                            label = "",
                            x = point.x,
                            y = point.y,
                            details = "",
                            treatment = "",
                            alternatives = emptyList()
                        )
                        requestOriginalPath?.let { cropFindingRegionFromFile(it, focusFinding) }
                            ?: requestPhotos.firstOrNull()?.let { cropFindingRegion(it, focusFinding) }
                    }
                }
                val visionPhotos = if (focusedRegion != null) requestPhotos + focusedRegion else requestPhotos
                val focusInstruction = if (requestFocusPoint != null) {
                    if (requestAr) {
                        " افحص المنطقة القريبة المرفقة بعناية أكبر، مع إبقاء الإحداثيات محسوبة على الصورة الأولى كاملة."
                    } else {
                        " Re-examine the attached close-up carefully while keeping coordinates relative to the first full image."
                    }
                } else ""
                val res = AiRouter.askVisionMulti(ctx, promptWithHistory + focusInstruction + jsonContract, visionPhotos)
                if (res.ok) {
                    val modeLbl = if (requestMode == 0) "فحص عبوة" else if (requestTreeCheckMode == 1) "تأكيد علاج" else "تشخيص نبات"
                    val parsedDiagnosis = parseStructuredDiagnosis(res.text, requestNote.ifBlank { modeLbl })
                    var diagnosis = if (requestMode == 1) gateCameraDiagnosis(parsedDiagnosis) else parsedDiagnosis
                    var providerUsed = res.providerUsed
                    if (requestMode == 1 && !diagnosis.noHazardFound) {
                        val candidates = diagnosis.findings.filter {
                            it.category.isHazard && it.x != null && it.y != null
                        }.take(8)
                        val originalPath = treePhotoPaths.firstOrNull()?.takeIf(String::isNotBlank)
                        val closeups = candidates.mapNotNull { finding ->
                            val crop = originalPath?.let { cropFindingRegionFromFile(it, finding) }
                                ?: requestPhotos.firstOrNull()?.let { cropFindingRegion(it, finding) }
                            crop?.let { finding to it }
                        }
                        if (closeups.isNotEmpty() && closeups.size == candidates.size) {
                            val closeupPrompt = if (requestAr) {
                                "افحص القصاصات القريبة المرفقة بالترتيب، واحدة لكل موضع. أعد JSON صالحاً فقط بمفتاح findings، وكل عنصر category وseverity وconfidence وconfirmed. لا تذكر أي دواء أو جرعة أو علاج أو فترة أمان."
                            } else {
                                "Inspect the attached close-up crops in order, one per candidate. Return valid JSON only with findings containing category, severity, confidence, and confirmed. Do not mention medicine, dosage, treatment, or PHI."
                            }
                            val closeupResult = AiRouter.askVisionMulti(ctx, closeupPrompt, closeups.map { it.second })
                            if (closeupResult.ok) {
                                val closeupDiagnosis = parseStructuredDiagnosis(closeupResult.text, "crop analysis")
                                diagnosis = refineCameraDiagnosis(diagnosis, closeupDiagnosis)
                                providerUsed = "${res.providerUsed} + ${closeupResult.providerUsed}"
                            } else {
                                diagnosis = refineCameraDiagnosis(
                                    diagnosis,
                                    StructuredDiagnosis("", "", "", "", "", emptyList())
                                )
                                aiError = tr(
                                    "تعذر تدقيق القصاصات القريبة: ${closeupResult.error}",
                                    "Close-up verification failed: ${closeupResult.error}"
                                )
                            }
                        }
                    }
                    aiBusy = false
                    structuredDiagnosis = diagnosis
                    selectedFindingIndex = 0
                    val primaryFinding = diagnosis.findings.firstOrNull()
                    val memoryRecord = buildString {
                        appendLine("CROP: ${diagnosis.crop}")
                        appendLine("DISEASE: ${diagnosis.disease}")
                        appendLine("ACTIVE: ${diagnosis.activeIngredient}")
                        appendLine("TREATMENT: ${primaryFinding?.treatment?.ifBlank { diagnosis.summary } ?: diagnosis.summary}")
                        append(diagnosis.summary)
                    }
                    aiAnswer = AgroBrain.recordAiDiagnosis(
                        ctx,
                        modeLbl,
                        requestNote,
                        memoryRecord,
                        providerUsed,
                        diagnosis.symptoms
                    )
                    aiProvider = providerUsed
                    addScanLog(modeLbl, requestNote, aiAnswer, providerUsed, requestPhotos.firstOrNull())
                    AgroBrain.tryAutoSyncDrive(ctx)
                    onBrainUpdated()
                } else {
                    aiBusy = false
                    val offline = if (requestMode == 1) {
                        AgroBrain.findOfflineCameraAdvice(ctx, "", requestNote, requestAr)
                    } else null
                    if (offline != null) {
                        aiAnswer = offline
                        aiProvider = if (requestAr) "المكتبة الأوفلاين" else "Offline library"
                    } else {
                        aiError = res.error
                        if (requestNote.isNotBlank()) offlineMatches = AgroBrain.searchLocal(ctx, requestNote, 3)
                    }
                }
            }
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\uD83D\uDCF7 الكاميرا الذكية (AI + سجل الصور)", "\uD83D\uDCF7 Smart Camera (AI + photo history)")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(mode == 0, { mode = 0; aiAnswer = ""; structuredDiagnosis = null; aiError = "" }, { Text(tr("فحص عبوة", "Bottle")) })
                        FilterChip(mode == 1, { mode = 1; aiAnswer = ""; structuredDiagnosis = null; aiError = "" }, { Text(tr("فحص الأشجار", "Trees")) })
                        FilterChip(mode == 2, { mode = 2; logRefresh++ }, { Text(tr("سجل الصور (7 أيام)", "Photo history (7 days)")) })
                    }

                    if (mode == 2) {
                        val logs = remember(logRefresh) { cleanupOldScanLogs(); loadScanLogs().objects().reversed() }
                        Text(
                            tr("تُحذف ملفات الصور بعد 7 أيام، وتبقى ملاحظات التشخيص. ذاكرة التطبيق منفصلة عن سجل الصور.",
                                "Photo files expire after 7 days; diagnosis notes remain. This history is separate from learned memory."),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (historyStatus.isNotBlank()) {
                            Text(
                                historyStatus,
                                color = if (historyStatusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        prefs().getString("photo_history_cleanup_error", null)?.let { cleanupError ->
                            Text(
                                tr("تعذر حذف بعض الصور: $cleanupError", "Some photos could not be removed: $cleanupError"),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (logs.isEmpty()) {
                            Text(tr("لا توجد صور محفوظة؛ الذاكرة الزراعية لا تتأثر بمسح السجل.", "No saved photo history; clearing it never changes learned memory."), style = MaterialTheme.typography.bodySmall)
                        } else {
                            logs.forEach { o ->
                                OutlinedCard(Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val p = o.optString("photoPath", "")
                                        val bmp = remember(p) { if (p.isNotBlank() && File(p).exists()) BitmapFactory.decodeFile(p) else null }
                                        if (bmp != null) {
                                            Image(bmp.asImageBitmap(), null, Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                        } else if (o.optBoolean("photoExpired")) {
                                            Text(tr("انتهى حفظ الصورة", "Photo expired"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("${o.optString("mode")} • ${AgroBrain.formatTime(o.optLong("ts"))}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
                                            Text(o.optString("answer"), style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { showClearHistoryConfirm = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(tr("مسح سجل الصور يدوياً", "Clear photo history manually")) }
                    } else {
                        if (mode == 0) {
                            val labels = listOf(tr("الوش الأمامي", "Front"), tr("الخلف والصلاحية", "Back / Expiry"), tr("الختم / الباركود", "Seal / Barcode"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                labels.forEachIndexed { idx, lbl ->
                                    val bmp = bottlePhotos[idx]
                                    Box(
                                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                            .clickable { activeSlot = idx; requestCameraCapture() }
                                            .padding(6.dp)
                                    ) {
                                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.height(60.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                            else Text("\uD83D\uDCF8", style = MaterialTheme.typography.titleLarge)
                                            Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(treeCheckMode == 0, { treeCheckMode = 0 }, { Text(tr("تشخيص عام", "Diagnose"), maxLines = 1) }, modifier = Modifier.weight(1f))
                                FilterChip(treeCheckMode == 1, { treeCheckMode = 1 }, { Text(tr("تأكيد نجاح الدواء", "Verify Spray"), maxLines = 1) }, modifier = Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(enabled = treePhotos.size < maxTreePhotos, onClick = { requestCameraCapture() }, modifier = Modifier.weight(1f)) { Text(tr("\uD83D\uDCF8 كاميرا", "\uD83D\uDCF8 Camera"), maxLines = 1) }
                                OutlinedButton(
                                    enabled = treePhotos.size < maxTreePhotos,
                                    onClick = {
                                        aiError = ""
                                        try {
                                            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        } catch (e: Exception) {
                                            aiError = tr("تعذر فتح معرض الصور: ${e.localizedMessage ?: e.javaClass.simpleName}.", "Could not open the photo picker: ${e.localizedMessage ?: e.javaClass.simpleName}.")
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(tr("\uD83D\uDDBC المعرض", "\uD83D\uDDBC Gallery"), maxLines = 1) }
                            }
                            if (treePhotos.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    treePhotos.forEachIndexed { idx, bmp ->
                                        Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))) {
                                            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                            Box(
                                                Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error)
                                                    .clickable {
                                                        treePhotos.removeAt(idx)
                                                        if (idx < treePhotoPaths.size) treePhotoPaths.removeAt(idx)
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) { Text("\u2715", color = Color.White, style = MaterialTheme.typography.labelSmall) }
                                        }
                                    }
                                }
                            }
                        }

                        if (photosToSend.isNotEmpty() && structuredDiagnosis == null) {
                            CameraPhotoPreview(
                                bitmap = photosToSend.first(),
                                focusPoint = focusedPhotoPoint,
                                onFocusPoint = { point ->
                                    focusedPhotoPoint = point
                                    userNote = "${userNote.trim()} ${tr("ركّز إعادة التحليل على النقطة", "Focus re-analysis near")} ${"%.2f".format(Locale.US, point.x)}, ${"%.2f".format(Locale.US, point.y)}".trim()
                                }
                            )
                        }

                        OutlinedTextField(
                            value = userNote,
                            onValueChange = { userNote = it },
                            label = { Text(tr("ملاحظة/اسم النبات أو العرض (مفيد للأوفلاين)", "Plant / symptom note")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            enabled = photosToSend.isNotEmpty() && !aiBusy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { runVisionAnalysis() }
                        ) {
                            Text(
                                if (aiBusy) tr("جارٍ تحليل الصور...", "Analyzing...")
                                else tr("\u2728 تحليل ذكي (${photosToSend.size} صور)", "\u2728 Analyze (${photosToSend.size})"),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = AgroReadexPro)
                            )
                        }

                        AiExternalShareRow(
                            promptText = "أنت خبير زراعي. ${ctx.farmLocationOrLegacy().aiRegionalContext(lang() == "ar")} محتاج تشخيصاً آمناً للمحصول ده." +
                                if (userNote.isNotBlank()) " ملاحظتي: $userNote" else ""
                        )

                        if (aiError.isNotBlank()) {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f))) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        tr("تعذّر التحليل أونلاين:\n• ", "AI unavailable:\n• ") + aiError,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Button(onClick = { runVisionAnalysis() }, modifier = Modifier.fillMaxWidth()) {
                                        Text(tr("حاول تاني", "Try again"))
                                    }
                                }
                            }
                        }
                        if (offlineMatches.isNotEmpty()) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2D1B4E).copy(alpha = 0.18f))) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(tr("\uD83E\uDDE0 أقرب خبرات محفوظة أوفلاين:", "\uD83E\uDDE0 Offline Matches:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                    offlineMatches.forEach { m ->
                                        Text("\u2022 ${m.crop} — ${m.disease}: ${m.symptoms}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        tr("هذه حالات مشابهة فقط، وليست وصفة علاج. أكد التشخيص ميدانياً.",
                                            "Similar cases only, not a treatment; confirm the diagnosis locally."),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (aiAnswer.isNotBlank()) {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E3F).copy(alpha = 0.14f))) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        tr("النتيجة (عبر $aiProvider) • سجل الصور لمدة 7 أيام:", "Result ($aiProvider) • photos kept for 7 days:"),
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = AgroReadexPro)
                                    )
                                    Text(
                                        aiAnswer,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = AgroReadexPro)
                                    )
                                    structuredDiagnosis?.let { diagnosis ->
                                        val findings = diagnosis.findings
                                        if (mode == 0) {
                                            findings.forEachIndexed { index, finding ->
                                                OutlinedCard(Modifier.fillMaxWidth()) {
                                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Text("${index + 1}. ${finding.label}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                                        if (finding.details.isNotBlank()) Text(finding.details, style = MaterialTheme.typography.labelSmall)
                                                        if (diagnosis.activeIngredient.isNotBlank()) {
                                                            Text(tr("المادة المقروءة من الملصق: ${diagnosis.activeIngredient}", "Label ingredient: ${diagnosis.activeIngredient}"), style = MaterialTheme.typography.labelSmall)
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            val hazards = findings.filter { it.category.isHazard }
                                            val notes = findings.filterNot { it.category.isHazard }
                                            if (notes.isNotEmpty()) {
                                                Row(
                                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    notes.forEachIndexed { index, note ->
                                                        AssistChip(
                                                            onClick = { selectedFindingIndex = findings.indexOf(note) },
                                                            label = { Text("${index + 1}. ${note.label}") }
                                                        )
                                                    }
                                                }
                                            }
                                            val hasMarkedHazard = hazards.any { it.x != null && it.y != null }
                                            if (hasMarkedHazard && photosToSend.isNotEmpty()) {
                                                Text(
                                                    tr("اضغط علامة الخطر للتكبير، واضغط مطولاً لإخفائها. اضغط الصورة لإعادة تركيز التحليل.",
                                                        "Tap a hazard ring to zoom, long-press to hide it, or tap the image to focus re-analysis."),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                FindingImageOverlay(
                                                    bitmap = photosToSend.first(),
                                                    findings = findings,
                                                    selectedIndex = selectedFindingIndex,
                                                    onSelect = { selectedFindingIndex = it },
                                                    onTapArea = { point ->
                                                        focusedPhotoPoint = point
                                                        userNote = "${userNote.trim()} ${tr("ركّز إعادة التحليل على النقطة", "Focus re-analysis near")} ${"%.2f".format(Locale.US, point.x)}, ${"%.2f".format(Locale.US, point.y)}".trim()
                                                    }
                                                )
                                            }
                                            findings.forEachIndexed { index, finding ->
                                                if (!finding.category.isHazard) return@forEachIndexed
                                                var expanded by remember(index) { mutableStateOf(false) }
                                                val severityLevel = when (finding.severity.lowercase()) {
                                                    "high", "severe", "مرتفع", "شديد" -> 1f
                                                    "medium", "moderate", "متوسط" -> 0.6f
                                                    "low", "خفيف", "منخفض" -> 0.25f
                                                    else -> 0f
                                                }
                                                OutlinedCard(
                                                    modifier = Modifier.fillMaxWidth().clickable { selectedFindingIndex = index },
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (selectedFindingIndex == index) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                                    )
                                                ) {
                                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text(
                                                            "${index + 1}. ${finding.label}",
                                                            fontWeight = FontWeight.Bold,
                                                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = AgroReadexPro)
                                                        )
                                                        if (finding.x != null && finding.y != null) {
                                                            val originalPath = treePhotoPaths.firstOrNull()?.takeIf(String::isNotBlank)
                                                            val crop = remember(originalPath, photosToSend.firstOrNull(), finding.x, finding.y) {
                                                                originalPath?.let { cropFindingRegionFromFile(it, finding) }
                                                                    ?: photosToSend.firstOrNull()?.let { cropFindingRegion(it, finding) }
                                                            }
                                                            crop?.let {
                                                                Image(
                                                                    it.asImageBitmap(),
                                                                    contentDescription = tr("قصاصة أصلية للموضع", "Unannotated close-up"),
                                                                    modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp)),
                                                                    contentScale = ContentScale.Crop
                                                                )
                                                            }
                                                        }
                                                        Text(
                                                            tr("الشدة: ${finding.severity.ifBlank { "غير محددة" }}", "Severity: ${finding.severity.ifBlank { "Unknown" }}"),
                                                            style = MaterialTheme.typography.labelMedium
                                                        )
                                                        if (severityLevel > 0f) {
                                                            LinearProgressIndicator(
                                                                progress = { severityLevel },
                                                                modifier = Modifier.fillMaxWidth(),
                                                                color = if (severityLevel >= 0.75f) MaterialTheme.colorScheme.error else Color(0xFFE68A00)
                                                            )
                                                        }
                                                        Text(
                                                            tr("ثقة الرصد الآلي: ${finding.confidencePercent?.let { "$it%" } ?: "غير متاحة"}",
                                                                "AI confidence: ${finding.confidencePercent?.let { "$it%" } ?: "unavailable"}"),
                                                            style = MaterialTheme.typography.labelSmall
                                                        )
                                                        Text(
                                                            tr("العناية: لا توجد معالجة مبيدات معتمدة لهذا التشخيص.", "Care: no pesticide treatment is approved for this finding."),
                                                            style = MaterialTheme.typography.bodySmall
                                                        )
                                                        Text(
                                                            tr("فترة الأمان قبل الحصاد: غير متاحة في مرجع محلي معتمد؛ راجع ملصق المنتج.",
                                                                "Pre-harvest interval: unavailable in an approved local reference; check the product label."),
                                                            style = MaterialTheme.typography.labelSmall
                                                        )
                                                        AgroGlossaryInfo(AgroGlossary.PHI)
                                                        TextButton(onClick = { expanded = !expanded }) {
                                                            Text(tr("تفاصيل السلامة ${if (expanded) "▲" else "▼"}", "Safety details ${if (expanded) "▲" else "▼"}"))
                                                        }
                                                        if (expanded) {
                                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                                Text(tr("🌿 المادة الفعالة: لا توجد بيانات مراجَعة.", "🌿 Active ingredient: no reviewed data."))
                                                                Text(tr("🧴 أدوية السوق: اسأل مهندساً محلياً ولا تعتمد على اسم مولّد.", "🧴 Market products: consult a local agronomist; do not use generated names."))
                                                                Text(tr("🪣 تحضير الرشة: لا تخلط قبل مراجعة ملصق العبوة.", "🪣 Tank preparation: follow the product label; do not guess a mix."))
                                                                Text(tr("💦 طريقة الرش: لا توجد طريقة معتمدة مسجلة لهذا التشخيص.", "💦 Application: no approved method is recorded for this finding."))
                                                                Text(tr("🛡 الأمان: التزم بالملصق وفترة الأمان وبإرشاد مهندس زراعي.", "🛡 Safety: follow the label, PHI, and local agronomist guidance."))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (hazards.isEmpty() && !diagnosis.noHazardFound) {
                                                Text(CLOSEUP_PHOTOS_REQUEST_AR, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Button(
                                            onClick = {
                                                val finding = findings.getOrNull(selectedFindingIndex) ?: findings.firstOrNull()
                                                correctionCrop = diagnosis.crop
                                                correctionDisease = finding?.label.orEmpty()
                                                correctionTreatment = finding?.treatment.orEmpty()
                                                showCorrectionDialog = true
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(tr("التشخيص مختلف؟ صحّح واحفظ", "Diagnosis wrong? Correct and save")) }
                                        if (correctionStatus.isNotBlank()) {
                                            Text(correctionStatus, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) } }
        )
        if (showCameraXCapture) {
            val outputPath = captureFilePath
            if (outputPath != null) {
                CameraXCaptureDialog(
                    outputFile = File(outputPath),
                    onCaptured = ::acceptCameraCapture,
                    onDismiss = {
                        File(outputPath).delete()
                        captureFilePath = null
                        showCameraXCapture = false
                    }
                )
            }
        }
        if (aiBusy && photosToSend.isNotEmpty()) {
            val visualProfile = LocalUiSettings.current.visualProfile()
            CameraAnalysisDialog(
                bitmap = photosToSend.first(),
                animationsEnabled = visualProfile.animationsEnabled,
                visualEffectsEnabled = visualProfile.visualEffectsEnabled
            )
        }
        if (showClearHistoryConfirm) {
            AlertDialog(
                onDismissRequest = { showClearHistoryConfirm = false },
                title = { Text(tr("مسح سجل الصور؟", "Clear photo history?")) },
                text = {
                    Text(
                        tr("سيتم حذف الصور وملاحظات سجل الصور فقط. ذاكرة وعقل التطبيق لن يتغيرا.",
                            "Only photo-history images and notes will be cleared. AgroBrain learned memory will not be changed.")
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        try {
                            val result = PhotoHistory.clear(ctx)
                            historyStatusError = result.failures > 0
                            historyStatus = if (result.failures == 0) {
                                tr("تم مسح سجل الصور؛ ذاكرة التطبيق لم تتغير.", "Photo history cleared; learned memory is unchanged.")
                            } else {
                                tr("تعذر حذف ${result.failures} صورة؛ أبقينا السجلات التي لم تُحذف.", "Could not delete ${result.failures} photo(s); their records were retained.")
                            }
                        } catch (e: Exception) {
                            historyStatusError = true
                            historyStatus = tr(
                                "تعذر مسح سجل الصور: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                "Could not clear photo history: ${e.localizedMessage ?: e.javaClass.simpleName}"
                            )
                        }
                        logRefresh++
                        showClearHistoryConfirm = false
                    }) { Text(tr("مسح الصور", "Clear photos")) }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistoryConfirm = false }) { Text(tr("إلغاء", "Cancel")) }
                }
            )
        }
        if (showCorrectionDialog) {
            AlertDialog(
                onDismissRequest = { showCorrectionDialog = false },
                title = { Text(tr("تصحيح التشخيص", "Correct diagnosis")) },
                text = {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            tr("سيُحفظ تصحيحك كخبرة جديدة، ولن يُستبدل تشخيص الذكاء الاصطناعي.", "Your correction is saved as a new lesson; the AI diagnosis will not be overwritten."),
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(correctionCrop, { correctionCrop = it }, label = { Text(tr("المحصول / الشجرة", "Crop / tree")) }, singleLine = true)
                        OutlinedTextField(correctionDisease, { correctionDisease = it }, label = { Text(tr("التشخيص الصحيح", "Correct diagnosis")) }, singleLine = true)
                        OutlinedTextField(correctionTreatment, { correctionTreatment = it }, label = { Text(tr("العناية أو العلاج", "Care / treatment")) })
                    }
                },
                confirmButton = {
                    Button(
                        enabled = correctionCrop.isNotBlank() && correctionDisease.isNotBlank(),
                        onClick = {
                            AgroBrain.addEntry(
                                ctx,
                                BrainEntry(
                                    id = UUID.randomUUID().toString(),
                                    crop = correctionCrop.trim(),
                                    disease = correctionDisease.trim(),
                                    symptoms = userNote.trim(),
                                    treatment = correctionTreatment.trim(),
                                    activeIngredient = "",
                                    source = "manual",
                                    provider = "farmer_correction",
                                    ts = System.currentTimeMillis()
                                )
                            )
                            FarmLearningStore.record(
                                context = ctx,
                                cropId = correctionCrop.trim(),
                                topic = "تشخيص مؤكد من المزارع",
                                outcome = correctionDisease.trim()
                            )
                            correctionStatus = tr("تم حفظ تصحيحك في ذاكرة التطبيق.", "Your correction was saved to learned memory.")
                            showCorrectionDialog = false
                            scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                            onBrainUpdated()
                        }
                    ) { Text(tr("حفظ التصحيح", "Save correction")) }
                },
                dismissButton = {
                    TextButton(onClick = { showCorrectionDialog = false }) { Text(tr("إلغاء", "Cancel")) }
                }
            )
        }
    }

    @Composable
    private fun VoiceAssistantDialog(onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        var question by remember { mutableStateOf("") }
        var answer by remember { mutableStateOf("") }
        var provider by remember { mutableStateOf("") }
        var status by remember { mutableStateOf("") }
        var statusIsError by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        val speechLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val recognized = if (result.resultCode == Activity.RESULT_OK) {
                result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            } else null
            if (recognized.isNullOrBlank()) {
                status = tr("لم نتلقَّ نصاً واضحاً. أعد المحاولة أو اكتب سؤالك.", "No clear speech was received. Try again or type your question.")
                statusIsError = true
            } else {
                question = recognized
                status = ""
                statusIsError = false
            }
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("المساعد الصوتي للمزرعة", "Voice farm assistant")) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        tr("اسأل بصوتك أو بالكتابة عن محصولك أو أعراض النبات. يعمل دون إنترنت بالرجوع للخبرات المحفوظة ومكتبة الأمراض.",
                            "Ask by voice or text about a crop or plant symptom. Offline fallback searches learned cases and the disease library."),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (ctx.lang() == "ar") "ar-EG" else "en-US")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, tr("اتكلم عن سؤالك الزراعي", "Speak your farm question"))
                                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (e: Exception) {
                                status = tr(
                                    "تعذر تشغيل التعرف الصوتي: ${e.localizedMessage ?: e.javaClass.simpleName}. اكتب سؤالك بدلاً من ذلك.",
                                    "Speech recognition is unavailable: ${e.localizedMessage ?: e.javaClass.simpleName}. Type your question instead."
                                )
                                statusIsError = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("🎙 تحدث الآن", "🎙 Speak now")) }
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        label = { Text(tr("سؤالك الزراعي", "Your farm question")) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Button(
                        enabled = question.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val request = question.trim()
                            busy = true
                            answer = ""
                            status = ""
                            scope.launch {
                                val result = AiRouter.askText(
                                    ctx,
                                    if (ctx.lang() == "ar") {
                                        "أنت مساعد زراعي. ${ctx.farmLocationOrLegacy().aiRegionalContext(true)} أجب بوضوح وباختصار عن سؤال المزارع التالي: $request. " +
                                            "لا تخترع جرعات مبيدات، وانصح بقراءة ملصق المنتج واستشارة مهندس زراعي عند الشك."
                                    } else {
                                        "You are a farm assistant. ${ctx.farmLocationOrLegacy().aiRegionalContext(false)} Answer clearly and briefly: $request. " +
                                            "Do not invent pesticide doses; advise checking the product label and consulting a local agronomist when uncertain."
                                    }
                                )
                                busy = false
                                if (result.ok) {
                                    answer = result.text
                                    provider = result.providerUsed
                                    status = tr("إجابة عبر ${result.providerUsed} وحُفظت في الذاكرة الزراعية.", "Answered by ${result.providerUsed}; saved to learned memory.")
                                    statusIsError = false
                                    AgroBrain.recordAiConsultation(ctx, "استشارة صوتية", request, result.text, result.providerUsed)
                                    scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                                } else {
                                    val offline = AgroBrain.findOfflineAdvice(ctx, "", request, ctx.lang() == "ar")
                                    if (offline != null) {
                                        answer = offline
                                        provider = tr("المكتبة الأوفلاين", "Offline library")
                                        status = tr("لا يتوفر اتصال AI الآن؛ هذه أقرب خبرة محفوظة.", "AI is unavailable; showing the closest saved guidance.")
                                        statusIsError = false
                                    } else {
                                        status = result.error
                                        statusIsError = true
                                    }
                                }
                            }
                        }
                    ) { Text(if (busy) tr("جارٍ تجهيز الإجابة…", "Preparing answer…") else tr("احصل على إجابة", "Get an answer")) }
                    if (status.isNotBlank()) {
                        Text(
                            status,
                            color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (answer.isNotBlank()) {
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(provider, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                Text(answer, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) } }
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun PhotoDiaryDialog(onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        var cropName by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var selectedPhoto by remember { mutableStateOf<Bitmap?>(null) }
        var status by remember { mutableStateOf("") }
        var statusError by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        var comparisonIds by remember { mutableStateOf<Pair<String, String>?>(null) }
        val entries = remember(refresh) { PhotoDiaryStore.entries(ctx) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                val decoded = decodeSampledBitmap(ctx, uri)
                if (decoded.bitmap != null) {
                    selectedPhoto = decoded.bitmap
                    status = ""
                } else {
                    status = decoded.error
                    statusError = true
                }
            }
        }

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(tr("دفتر صور المحاصيل", "Crop photo diary"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    tr("صور الدفتر تبقى حتى تحذفها يدوياً، وهي منفصلة عن صور تشخيص AI التي تنتهي بعد 7 أيام وعن الذاكرة الزراعية.",
                        "Diary photos stay until you delete them. They are separate from 7-day AI scan photos and learned memory."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(cropName, { cropName = it }, label = { Text(tr("اسم المحصول أو الشجرة", "Crop or tree")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text(tr("ملاحظة النمو أو الخدمة", "Growth or care note")) }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (selectedPhoto == null) tr("اختر صورة للدفتر", "Choose diary photo") else tr("استبدال الصورة", "Replace photo")) }
                selectedPhoto?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop) }
                Button(
                    enabled = cropName.isNotBlank() && selectedPhoto != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        try {
                            PhotoDiaryStore.add(ctx, cropName, note, requireNotNull(selectedPhoto))
                            cropName = ""
                            note = ""
                            selectedPhoto = null
                            status = tr("تم حفظ صورة وملاحظة المتابعة.", "Photo diary entry saved.")
                            statusError = false
                            refresh++
                        } catch (e: Exception) {
                            status = tr(
                                "تعذر حفظ صورة الدفتر: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                "Could not save diary photo: ${e.localizedMessage ?: e.javaClass.simpleName}"
                            )
                            statusError = true
                        }
                    }
                ) { Text(tr("حفظ في دفتر الصور", "Save to photo diary")) }
                if (status.isNotBlank()) {
                    Text(status, color = if (statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                }
                HorizontalDivider()
                Text(tr("المتابعات المحفوظة (${entries.size})", "Saved entries (${entries.size})"), fontWeight = FontWeight.Bold)
                if (entries.isEmpty()) {
                    Text(tr("لا توجد صور متابعة بعد. أضف صورة لمقارنة نمو المحصول بمرور الوقت.", "No diary entries yet. Add photos to track crop growth over time."), style = MaterialTheme.typography.bodySmall)
                }
                entries.forEachIndexed { index, entry ->
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val photo = remember(entry.photoPath, refresh) {
                                if (File(entry.photoPath).isFile) BitmapFactory.decodeFile(entry.photoPath) else null
                            }
                            if (photo != null) Image(photo.asImageBitmap(), null, Modifier.size(68.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry.crop, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                if (entry.note.isNotBlank()) Text(entry.note, style = MaterialTheme.typography.labelSmall)
                                Text(AgroBrain.formatTime(entry.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (index < entries.lastIndex) {
                                    TextButton(
                                        onClick = { comparisonIds = entry.id to entries[index + 1].id },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) { Text(tr("قارن بالصورة الأقدم", "Compare with older photo"), style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                            IconButton(
                                onClick = {
                                    try {
                                        PhotoDiaryStore.delete(ctx, entry.id)
                                        refresh++
                                        status = tr("تم حذف صورة الدفتر.", "Diary photo deleted.")
                                        statusError = false
                                    } catch (e: Exception) {
                                        status = tr(
                                            "تعذر حذف صورة الدفتر: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                            "Could not delete diary photo: ${e.localizedMessage ?: e.javaClass.simpleName}"
                                        )
                                        statusError = true
                                    }
                                }
                            ) { Icon(Icons.Default.Delete, tr("حذف صورة الدفتر", "Delete diary photo"), tint = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                comparisonIds?.let { (newerId, olderId) ->
                    val newer = entries.firstOrNull { it.id == newerId }
                    val older = entries.firstOrNull { it.id == olderId }
                    if (newer != null && older != null) {
                        AlertDialog(
                            onDismissRequest = { comparisonIds = null },
                            title = { Text(tr("مقارنة قبل / بعد", "Before / after comparison")) },
                            text = {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(older to tr("قبل", "Before"), newer to tr("بعد", "After")).forEach { (entry, label) ->
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                            val image = remember(entry.photoPath, refresh) {
                                                if (File(entry.photoPath).isFile) BitmapFactory.decodeFile(entry.photoPath) else null
                                            }
                                            if (image != null) {
                                                Image(image.asImageBitmap(), null, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                            } else {
                                                Text(tr("الصورة غير متاحة", "Photo unavailable"), style = MaterialTheme.typography.labelSmall)
                                            }
                                            Text(AgroBrain.formatTime(entry.createdAt), style = MaterialTheme.typography.labelSmall)
                                            if (entry.note.isNotBlank()) Text(entry.note, style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { comparisonIds = null }) { Text(tr("إغلاق", "Close")) } }
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ShoppingSheet(crops: List<JSONObject>, onDismiss: () -> Unit) {
        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val lines = remember {
            val out = mutableListOf<String>()
            crops.forEach { c ->
                val id = c.getString("id")
                val cName = c.getString(lang())
                val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
                val all = cropPlan(c) + c.optJSONArray("extras")?.objects().orEmpty().filter { it.optString("variety") in owned }
                all.filter { it.optInt("month") == month && it.optString("activeIngredient").isNotEmpty() }.forEach { t ->
                    val isDone = prefs().getBoolean("done_${year}_${id}_${month}_${t.optString("en")}", false)
                    val ingredientNote = if (t.optBoolean("treatmentUnverified", false)) {
                        tr(
                            " (مادة تاريخية غير مراجعة؛ لا تشترِ بناءً عليها)",
                            " (unverified historical ingredient; do not purchase based on this)"
                        )
                    } else " (${t.optString("activeIngredient")})"
                    if (!isDone) out.add("\u2022 $cName: ${t.optString(lang())}$ingredientNote")
                }
            }
            out
        }
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.padding(20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("\uD83D\uDED2 قايمة مشتريات شهر $month", "\uD83D\uDED2 Shopping List \u2014 Month $month"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (lines.isEmpty()) Text(tr("كل رشات الشهر ده متسجلة كمكتملة أو مفيش رشات مطلوبة.", "No pending sprays left for this month."))
                else {
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Button(
                        onClick = {
                            val text = tr("قايمة مشتريات AgroPlan (شهر $month):\n", "AgroPlan Shopping List (Month $month):\n") + lines.joinToString("\n")
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("مشاركة على واتساب", "Share on WhatsApp")) }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("إغلاق", "Close")) }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SprayHistorySheet(crops: List<JSONObject>, onDismiss: () -> Unit) {
        val ar = lang() == "ar"
        val year = today.get(Calendar.YEAR)
        val records = remember {
            val out = mutableListOf<String>()
            crops.forEach { c ->
                val id = c.getString("id")
                val cName = c.getString(lang())
                val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
                val all = cropPlan(c) + c.optJSONArray("extras")?.objects().orEmpty().filter { it.optString("variety") in owned }
                for (m in 1..12) {
                    all.filter { it.optInt("month") == m }.forEach { t ->
                        val isDone = prefs().getBoolean("done_${year}_${id}_${m}_${t.optString("en")}", false)
                        if (isDone) {
                            val ai = t.optString("activeIngredient", "")
                            val aiPart = when {
                                ai.isEmpty() -> ""
                                t.optBoolean("treatmentUnverified", false) ->
                                    tr(" (مادة تاريخية غير مراجعة)", " (unverified historical ingredient)")
                                else -> " ($ai)"
                            }
                            out.add(tr("شهر $m \u2022 $cName: ${t.optString(lang())}$aiPart", "Month $m \u2022 $cName: ${t.optString(lang())}$aiPart"))
                        }
                    }
                }
            }
            out
        }
        val yearExp = remember { loadLedger().objects().filter { it.optString("type") == "expense" && entryYear(it) == year }.sumOf { it.optDouble("amount", 0.0) } }
        val yearRev = remember { loadLedger().objects().filter { it.optString("type") == "income" && entryYear(it) == year }.sumOf { it.optDouble("amount", 0.0) } }

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("\uD83D\uDCCB سجل الرش وتقرير المهندس ($year)", "\uD83D\uDCCB Spray History & Report ($year)"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (records.isEmpty()) Text(tr("لسه مفيش رشات متسجلة كمكتملة في سنة $year.", "No completed sprays recorded in $year yet."))
                else records.forEach { Text("\u2705 $it", style = MaterialTheme.typography.bodyMedium) }
                HorizontalDivider()
                Text(
                    tr("ملخص مالي للسنة: مصروفات ${fmt(yearExp, ar, 0)} ج | مبيعات ${fmt(yearRev, ar, 0)} ج | صافي ${fmt(yearRev - yearExp, ar, 0)} ج",
                        "Year totals: Exp ${fmt(yearExp, ar, 0)} | Sales ${fmt(yearRev, ar, 0)} | Net ${fmt(yearRev - yearExp, ar, 0)} EGP"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = {
                        val header = tr("تقرير AgroPlan للمهندس الزراعي (سنة $year):\n", "AgroPlan Agronomist Report ($year):\n")
                        val body = if (records.isEmpty()) tr("لا توجد رشات مسجلة بعد.", "No sprays recorded yet.") else records.joinToString("\n") { "\u2022 $it" }
                        val finance = tr("\n\nالمصروفات: ${fmt(yearExp, ar, 0)} ج.م\nالمبيعات: ${fmt(yearRev, ar, 0)} ج.م\nصافي الربح: ${fmt(yearRev - yearExp, ar, 0)} ج.م",
                            "\n\nExpenses: ${fmt(yearExp, ar, 0)} EGP\nSales: ${fmt(yearRev, ar, 0)} EGP\nNet Profit: ${fmt(yearRev - yearExp, ar, 0)} EGP")
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, header + body + finance), null))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(tr("مشاركة التقرير على واتساب", "Share Report on WhatsApp")) }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("إغلاق", "Close")) }
            }
        }
    }

    @Composable
    private fun MixCheckDialog(onDismiss: () -> Unit) {
        val ar = lang() == "ar"
        var matA by remember { mutableStateOf("sulfur") }
        var matB by remember { mutableStateOf("oil") }
        val (statusTitle, reason, statusColor) = checkMix(matA, matB, ar)

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\uD83E\uDDEA مقياس خلط المبيدات", "\uD83E\uDDEA Compatibility Check")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        tr("الفحص تنبيه أولي حسب فئة المادة فقط، وليس اعتماداً للخلطة. الملصق الزراعي للمنتج هو المرجع؛ لا تخلط عند غياب موافقة واضحة.",
                            "This is a preliminary material-class warning, not mixture approval. Product labels govern; do not mix without explicit label permission."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(tr("المادة الأولى:", "First material:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        mixMaterials.forEach { (id, labels) -> FilterChip(matA == id, { matA = id }, { Text(if (ar) labels.first else labels.second) }) }
                    }
                    Text(tr("المادة التانية:", "Second material:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        mixMaterials.forEach { (id, labels) -> FilterChip(matB == id, { matB = id }, { Text(if (ar) labels.first else labels.second) }) }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = statusColor.copy(alpha = 0.14f))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(statusTitle, color = statusColor, fontWeight = FontWeight.Bold)
                            Text(reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) } }
        )
    }

    // --- Modern Redesigned LedgerSheet (Clean 3-Dropdown Filters + Profit Hero + Add Modal) ---
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun LedgerSheet(crops: List<JSONObject>, onChanged: () -> Unit, onDismiss: () -> Unit) {
        val ar = lang() == "ar"
        val currentYear = today.get(Calendar.YEAR)
        var entries by remember { mutableStateOf(loadLedger().objects()) }
        var selectedYear by remember { mutableIntStateOf(currentYear) }
        var selectedMonth by remember { mutableIntStateOf(0) }
        var filterCropId by remember { mutableStateOf("all") }
        var showAllCropsSummary by remember { mutableStateOf(false) }

        // Separate Add Entry Dialog state
        var showAddDialog by remember { mutableStateOf(false) }
        var isExpense by remember { mutableStateOf(true) }
        var selectedCrop by remember { mutableStateOf(crops.firstOrNull()?.getString("id") ?: "orange") }
        var title by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }

        var editingIndex by remember { mutableStateOf<Int?>(null) }
        var editTitle by remember { mutableStateOf("") }
        var editAmount by remember { mutableStateOf("") }
        var editIsExpense by remember { mutableStateOf(true) }
        var editCrop by remember { mutableStateOf("orange") }

        var mergeMode by remember { mutableStateOf(false) }
        val selectedForMerge = remember { mutableStateListOf<Int>() }
        var showMergeDialog by remember { mutableStateOf(false) }
        var mergeName by remember { mutableStateOf("") }
        var mergeType by remember { mutableStateOf("expense") }

        var showCloseYear by remember { mutableStateOf(false) }

        val years = remember(entries) { (entries.map { entryYear(it) } + currentYear).distinct().sortedDescending() }
        val periodEntries = entries.mapIndexed { idx, obj -> idx to obj }
            .filter { (_, obj) ->
                (selectedYear == 0 || entryYear(obj) == selectedYear) &&
                    (selectedMonth == 0 || entryMonth(obj) == selectedMonth)
            }
        val filtered = periodEntries.filter { (_, obj) ->
            filterCropId == "all" || obj.optString("crop") == filterCropId
        }

        val totalExp = filtered.filter { it.second.optString("type") == "expense" }.sumOf { it.second.optDouble("amount", 0.0) }
        val totalRev = filtered.filter { it.second.optString("type") == "income" }.sumOf { it.second.optDouble("amount", 0.0) }
        val profit = totalRev - totalExp

        val cropOptions = remember(crops, ar) {
            listOf("all" to tr("كل المحاصيل", "All crops")) +
                crops.map { it.getString("id") to it.getString(lang()) }
        }
        val yearOptions = remember(years, ar) {
            listOf("0" to tr("كل السنوات", "All yrs")) +
                years.map { it.toString() to digits(it.toString(), ar) }
        }
        val monthOptions = remember(ar) {
            listOf("0" to tr("كل الشهور", "All mo")) +
                (1..12).map { it.toString() to tr("شهر ${digits(it.toString(), ar)}", "M$it") }
        }

        // Dedicated Add Entry Modal
        if (showAddDialog) {
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text(tr("➕ إضافة عملية جديدة", "➕ Add New Entry"), fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SegmentedBar(
                            labels = listOf(tr("مصروف", "Expense"), tr("بيع / إنتاج", "Sale / Income")),
                            selectedIndex = if (isExpense) 0 else 1,
                            onSelect = { isExpense = (it == 0) }
                        )
                        FilterDropdownPill(
                            label = tr("اختر المحصول", "Select crop"),
                            options = crops.map { it.getString("id") to it.getString(lang()) },
                            selectedKey = selectedCrop,
                            onSelect = { selectedCrop = it },
                            iconForKey = { id -> crops.firstOrNull { it.optString("id") == id }?.optString("icon") }
                        )
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text(tr("البيان (مثال: رشة نحاس / بيع برتقال)", "Note")) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it },
                            label = { Text(tr("المبلغ (ج.م)", "Amount (EGP)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                dismissButton = { TextButton({ showAddDialog = false }) { Text(tr("إلغاء", "Cancel")) } },
                confirmButton = {
                    Button(
                        enabled = amount.num() > 0,
                        onClick = {
                            val arr = loadLedger()
                            arr.put(
                                JSONObject()
                                    .put("type", if (isExpense) "expense" else "income")
                                    .put("crop", selectedCrop)
                                    .put("title", title.ifBlank { if (isExpense) tr("مصروف عام", "Expense") else tr("مبيعات", "Sale") })
                                    .put("amount", amount.num())
                                    .put("ts", System.currentTimeMillis())
                            )
                            saveLedger(arr)
                            entries = arr.objects()
                            title = ""; amount = ""
                            onChanged()
                            showAddDialog = false
                        }
                    ) { Text(tr("حفظ العملية", "Save")) }
                }
            )
        }

        if (showAllCropsSummary) {
            val allExp = periodEntries.filter { it.second.optString("type") == "expense" }.sumOf { it.second.optDouble("amount", 0.0) }
            val allRev = periodEntries.filter { it.second.optString("type") == "income" }.sumOf { it.second.optDouble("amount", 0.0) }
            val allNet = allRev - allExp
            AlertDialog(
                onDismissRequest = { showAllCropsSummary = false },
                title = { Text(tr("\uD83D\uDCCA صافي ربح كل المحاصيل", "\uD83D\uDCCA All Crops Profit Summary")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(tr("المصروفات الكلية: ${fmt(allExp, ar, 0)} ج.م", "Total Exp: ${fmt(allExp, ar, 0)} EGP"))
                                Text(tr("المبيعات الكلية: ${fmt(allRev, ar, 0)} ج.م", "Total Sales: ${fmt(allRev, ar, 0)} EGP"))
                                Text(
                                    tr("صافي الربح الكلي: ${fmt(allNet, ar, 0)} ج.م", "Total Net: ${fmt(allNet, ar, 0)} EGP"),
                                    fontWeight = FontWeight.Bold,
                                    color = if (allNet >= 0) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        crops.forEach { c ->
                            val cid = c.getString("id")
                            val cList = periodEntries.filter { it.second.optString("crop") == cid }
                            if (cList.isNotEmpty()) {
                                val ce = cList.filter { it.second.optString("type") == "expense" }.sumOf { it.second.optDouble("amount", 0.0) }
                                val cr = cList.filter { it.second.optString("type") == "income" }.sumOf { it.second.optDouble("amount", 0.0) }
                                val cn = cr - ce
                                OutlinedCard(Modifier.fillMaxWidth().clickable {
                                    filterCropId = cid; selectedCrop = cid; showAllCropsSummary = false
                                }) {
                                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            AgroGlyph(agroGlyphTypeFromLegacy(c.optString("icon")), iconSize = 28.dp)
                                            Text(c.getString(lang()), fontWeight = FontWeight.Bold)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(tr("صرف: ${fmt(ce, ar, 0)} | بيع: ${fmt(cr, ar, 0)}", "E:${fmt(ce, ar, 0)} S:${fmt(cr, ar, 0)}"), style = MaterialTheme.typography.labelSmall)
                                            Text(tr("صافي: ${fmt(cn, ar, 0)} ج", "Net: ${fmt(cn, ar, 0)}"), fontWeight = FontWeight.Bold, color = if (cn >= 0) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton({ showAllCropsSummary = false }) { Text(tr("إغلاق", "Close")) } }
            )
        }

        if (editingIndex != null) {
            AlertDialog(
                onDismissRequest = { editingIndex = null },
                title = { Text(tr("تعديل العملية", "Edit Entry")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SegmentedBar(
                            labels = listOf(tr("مصروف", "Expense"), tr("بيع / إنتاج", "Sale")),
                            selectedIndex = if (editIsExpense) 0 else 1,
                            onSelect = { editIsExpense = (it == 0) }
                        )
                        FilterDropdownPill(
                            label = tr("المحصول", "Crop"),
                            options = crops.map { it.getString("id") to it.getString(lang()) },
                            selectedKey = editCrop,
                            onSelect = { editCrop = it },
                            iconForKey = { id -> crops.firstOrNull { it.optString("id") == id }?.optString("icon") }
                        )
                        OutlinedTextField(editTitle, { editTitle = it }, label = { Text(tr("البيان / الاسم", "Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            editAmount, { editAmount = it },
                            label = { Text(tr("المبلغ (ج.م)", "Amount (EGP)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(enabled = editAmount.num() > 0, onClick = {
                        val idx = editingIndex ?: return@Button
                        val arr = loadLedger()
                        if (idx in 0 until arr.length()) {
                            val old = arr.getJSONObject(idx)
                            old.put("type", if (editIsExpense) "expense" else "income")
                            old.put("crop", editCrop)
                            old.put("title", editTitle.ifBlank { if (editIsExpense) tr("مصروف عام", "Expense") else tr("مبيعات", "Sale") })
                            old.put("amount", editAmount.num())
                            arr.put(idx, old)
                            saveLedger(arr)
                            entries = arr.objects()
                            onChanged()
                        }
                        editingIndex = null
                    }) { Text(tr("حفظ التعديل", "Save")) }
                },
                dismissButton = { TextButton({ editingIndex = null }) { Text(tr("إلغاء", "Cancel")) } }
            )
        }

        if (showMergeDialog && selectedForMerge.size >= 2) {
            val mergeObjs = selectedForMerge.mapNotNull { entries.getOrNull(it) }
            val mergedTotal = mergeObjs.sumOf { it.optDouble("amount", 0.0) }
            val firstCrop = mergeObjs.firstOrNull()?.optString("crop") ?: (crops.firstOrNull()?.getString("id") ?: "orange")
            val firstTs = mergeObjs.maxOfOrNull { it.optLong("ts", System.currentTimeMillis()) } ?: System.currentTimeMillis()
            AlertDialog(
                onDismissRequest = { showMergeDialog = false },
                title = { Text(tr("دمج ${mergeObjs.size} عمليات", "Merge ${mergeObjs.size} Entries")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SegmentedBar(
                            labels = listOf(tr("مصروف", "Expense"), tr("بيع / إنتاج", "Sale")),
                            selectedIndex = if (mergeType == "expense") 0 else 1,
                            onSelect = { mergeType = if (it == 0) "expense" else "income" }
                        )
                        OutlinedTextField(mergeName, { mergeName = it }, label = { Text(tr("الاسم الموحد بعد الدمج", "Merged name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(tr("الإجمالي المجمّع: ${fmt(mergedTotal, ar, 0)} ج.م", "Total: ${fmt(mergedTotal, ar, 0)} EGP"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                },
                confirmButton = {
                    Button(enabled = mergeName.isNotBlank() && mergedTotal > 0, onClick = {
                        val toRemove = selectedForMerge.toSet()
                        val arr = loadLedger()
                        val newArr = JSONArray()
                        for (i in 0 until arr.length()) if (i !in toRemove) newArr.put(arr.getJSONObject(i))
                        newArr.put(JSONObject().put("type", mergeType).put("crop", firstCrop).put("title", mergeName.trim()).put("amount", mergedTotal).put("ts", firstTs))
                        saveLedger(newArr)
                        entries = newArr.objects()
                        selectedForMerge.clear(); mergeMode = false; showMergeDialog = false
                        onChanged()
                    }) { Text(tr("تأكيد الدمج", "Merge")) }
                },
                dismissButton = { TextButton({ showMergeDialog = false }) { Text(tr("إلغاء", "Cancel")) } }
            )
        }

        if (showCloseYear) {
            val yearLabel = if (selectedYear == 0) tr("كل السنوات", "All years") else selectedYear.toString()
            val cropLabel = if (filterCropId == "all") tr("كل المحاصيل", "All crops") else crops.firstOrNull { it.getString("id") == filterCropId }?.optString(lang()) ?: filterCropId
            AlertDialog(
                onDismissRequest = { showCloseYear = false },
                title = { Text(tr("تقفيل حساب $cropLabel ($yearLabel)", "Summary")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("المصروفات: ${fmt(totalExp, ar, 0)} ج.م", "Expenses: ${fmt(totalExp, ar, 0)} EGP"))
                        Text(tr("المبيعات: ${fmt(totalRev, ar, 0)} ج.م", "Sales: ${fmt(totalRev, ar, 0)} EGP"))
                        Text(tr("صافي الربح: ${fmt(profit, ar, 0)} ج.م", "Net Profit: ${fmt(profit, ar, 0)} EGP"), fontWeight = FontWeight.Bold, color = if (profit >= 0) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val summary = tr(
                            "تقفيل حساب $cropLabel ($yearLabel)\nالمصروفات: ${fmt(totalExp, ar, 0)} ج.م\nالمبيعات: ${fmt(totalRev, ar, 0)} ج.م\nصافي الربح: ${fmt(profit, ar, 0)} ج.م",
                            "Summary $cropLabel ($yearLabel)\nExpenses: ${fmt(totalExp, ar, 0)}\nSales: ${fmt(totalRev, ar, 0)}\nNet: ${fmt(profit, ar, 0)} EGP"
                        )
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, summary), null))
                    }) { Text(tr("مشاركة واتساب", "Share")) }
                },
                dismissButton = { TextButton({ showCloseYear = false }) { Text(tr("إغلاق", "Close")) } }
            )
        }

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("\uD83D\uDCB0 دفتر المصروفات والإنتاج", "\uD83D\uDCB0 Farm Ledger"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable { showAllCropsSummary = true }
                    ) {
                        Text(
                            tr("\uD83D\uDCCA كل المحاصيل", "\uD83D\uDCCA All Crops"),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Clean Single-Row 3-Filter Dropdown Bar
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterDropdownPill(
                        label = tr("المحصول", "Crop"),
                        options = cropOptions,
                        selectedKey = filterCropId,
                        onSelect = {
                            filterCropId = it
                            if (it != "all") selectedCrop = it
                            selectedForMerge.clear()
                        },
                        modifier = Modifier.weight(1.3f),
                        iconForKey = { id -> crops.firstOrNull { it.optString("id") == id }?.optString("icon") }
                    )
                    FilterDropdownPill(
                        label = tr("السنة", "Year"),
                        options = yearOptions,
                        selectedKey = selectedYear.toString(),
                        onSelect = { selectedYear = it.toIntOrNull() ?: currentYear; selectedForMerge.clear() },
                        modifier = Modifier.weight(0.95f)
                    )
                    FilterDropdownPill(
                        label = tr("الشهر", "Month"),
                        options = monthOptions,
                        selectedKey = selectedMonth.toString(),
                        onSelect = { selectedMonth = it.toIntOrNull() ?: 0; selectedForMerge.clear() },
                        modifier = Modifier.weight(0.95f)
                    )
                }

                // Modern Net Profit Hero Card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, (if (profit >= 0) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error).copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("صافي الربح", "Net Profit"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${fmt(profit, ar, 0)}" + tr(" ج.م", " EGP"),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (profit >= 0) Color(0xFF4ADE80) else MaterialTheme.colorScheme.error
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFF87171).copy(alpha = 0.12f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(tr("المصروفات", "Expenses"), style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171))
                                    Text(fmt(totalExp, ar, 0) + tr(" ج", " EGP"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF4ADE80).copy(alpha = 0.12f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(tr("المبيعات", "Sales"), style = MaterialTheme.typography.labelSmall, color = Color(0xFF4ADE80))
                                    Text(fmt(totalRev, ar, 0) + tr(" ج", " EGP"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                }

                // Primary Action Row
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(tr("➕ إضافة عملية جديدة", "➕ Add New Entry"), fontWeight = FontWeight.Bold)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showCloseYear = true }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Text(tr("\uD83D\uDCCA تقفيل / واتساب", "\uD83D\uDCCA Summary"), maxLines = 1)
                    }
                    OutlinedButton(onClick = { mergeMode = !mergeMode; if (!mergeMode) selectedForMerge.clear() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                        Text(if (mergeMode) tr("إلغاء الدمج", "Cancel") else tr("\uD83D\uDD17 دمج عمليات", "\uD83D\uDD17 Merge"), maxLines = 1)
                    }
                }

                if (mergeMode && selectedForMerge.size >= 2) {
                    Button(onClick = {
                        val first = entries.getOrNull(selectedForMerge.first())
                        mergeName = first?.optString("title") ?: ""
                        mergeType = first?.optString("type") ?: "expense"
                        showMergeDialog = true
                    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Text(tr("دمج المحدد (${selectedForMerge.size} عمليات)", "Merge Selected (${selectedForMerge.size})"))
                    }
                }

                HorizontalDivider()
                Text(tr("سجل العمليات (${filtered.size})", "Transactions (${filtered.size})"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                if (filtered.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            tr("مفيش عمليات مسجلة في الفترة دي. اضغط «إضافة عملية جديدة» فوق للبدء.", "No transactions here yet."),
                            Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                filtered.reversed().forEach { (origIdx, e) ->
                    val isExp = e.optString("type") == "expense"
                    val sign = if (isExp) "-" else "+"
                    val amtColor = if (isExp) Color(0xFFF87171) else Color(0xFF4ADE80)
                    val cropIcon = crops.firstOrNull { it.getString("id") == e.optString("crop") }?.optString("icon") ?: "•"
                    val dateStr = formatEntryDate(e.optLong("ts", 0L))
                    val checked = origIdx in selectedForMerge

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = mergeMode) {
                            if (checked) selectedForMerge.remove(origIdx) else selectedForMerge.add(origIdx)
                        }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (mergeMode) {
                                Checkbox(checked = checked, onCheckedChange = { on -> if (on) { if (!checked) selectedForMerge.add(origIdx) } else selectedForMerge.remove(origIdx) })
                            }
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(amtColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                AgroGlyph(agroGlyphTypeFromLegacy(cropIcon), iconSize = 28.dp)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(e.optString("title"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                if (dateStr.isNotEmpty()) Text(dateStr, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("$sign${fmt(e.optDouble("amount"), ar, 0)}" + tr(" ج", " EGP"), color = amtColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            if (!mergeMode) {
                                IconButton(onClick = {
                                    editingIndex = origIdx; editTitle = e.optString("title")
                                    editAmount = e.optDouble("amount", 0.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }
                                    editIsExpense = isExp; editCrop = e.optString("crop", crops.firstOrNull()?.getString("id") ?: "orange")
                                }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp)) }
                                IconButton(onClick = {
                                    val arr = loadLedger(); val newArr = JSONArray()
                                    for (i in 0 until arr.length()) if (i != origIdx) newArr.put(arr.getJSONObject(i))
                                    saveLedger(newArr); entries = newArr.objects(); onChanged()
                                }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(tr("إغلاق", "Close")) }
            }
        }
    }

    @Composable
    private fun BackupDialog(onDone: () -> Unit) {
        var jsonText by remember { mutableStateOf(exportPrefsJson()) }
        var status by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDone,
            title = { Text(tr("\uD83D\uDCBE نسخ احتياطي واسترجاع", "\uD83D\uDCBE Backup & Restore")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("انسخ النص ده واحفظه عندك، أو الصق نسخة قديمة واضغط «استرجاع».", "Copy this JSON to save your data, or paste an old backup and tap Restore."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = jsonText, onValueChange = { jsonText = it }, modifier = Modifier.fillMaxWidth().height(170.dp), textStyle = MaterialTheme.typography.bodySmall)
                    if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ok = importPrefsJson(jsonText)
                    status = if (ok) tr("\u2705 تم الاسترجاع بنجاح", "\u2705 Restored successfully") else tr("\u26a0\ufe0f النص غير صالح", "\u26a0\ufe0f Invalid JSON")
                }) { Text(tr("استرجاع", "Restore")) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, exportPrefsJson()), null))
                    }) { Text(tr("مشاركة", "Share")) }
                    TextButton(onClick = onDone) { Text(tr("إغلاق", "Close")) }
                }
            }
        )
    }

    @Composable
    fun Block(c: JSONObject, open: () -> Unit, onDeleteCustom: (() -> Unit)? = null) {
        val id = c.getString("id")
        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
        val all = cropPlan(c) + c.optJSONArray("extras")?.objects().orEmpty().filter { it.optString("variety") in owned }
        val due = all.filter { it.optInt("month") == month }
        val done = due.count { prefs().getBoolean("done_${year}_${id}_${month}_${it.optString("en")}", false) }
        val progress = if (due.isEmpty()) 1f else done.toFloat() / due.size.toFloat()
        val mode = prefs().getString("crop_mode_$id", "mature") ?: "mature"

        val colors = when (id) {
            "orange" -> listOf(Color(0xFF7C2D12), Color(0xFFD97706))
            "mandarin" -> listOf(Color(0xFF7C2D12), Color(0xFF15803D))
            "mango" -> listOf(Color(0xFF14532D), Color(0xFFA16207))
            "banana" -> listOf(Color(0xFF064E3B), Color(0xFF16A34A))
            else -> listOf(Color(0xFF1E3A8A), Color(0xFF0F766E))
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(colors))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
                .clickable(onClick = open)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.getString(lang()), color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val modeTag = if (mode == "planting") tr("🌱 وضع: لسه هزرع", "🌱 New planting") else tr("🌳 وضع: شجر مثمر", "🌳 Mature")
                    val badge = if (due.isEmpty()) "$modeTag • " + tr("مفيش مهام الشهر ده", "No tasks")
                    else "$modeTag • " + tr("مكتمل $done من ${due.size}", "$done / ${due.size}")
                    Text(badge, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onDeleteCustom != null) {
                        IconButton(onClick = onDeleteCustom) {
                            Icon(Icons.Default.Delete, null, tint = Color.White.copy(alpha = 0.85f))
                        }
                    }
                    AgroGlyph(agroGlyphTypeFromLegacy(c.getString("icon")), iconSize = 48.dp)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                color = Color(0xFF86EFAC),
                trackColor = Color.White.copy(alpha = 0.22f)
            )
        }
    }

    @Composable
    fun Detail(
        c: JSONObject,
        focusedUpdateId: String? = null,
        onUpdateHandled: () -> Unit = {},
        onBrainUpdated: () -> Unit
    ) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val ar = lang() == "ar"
        val id = c.getString("id")
        val cAr = c.getString("ar")
        val cEn = c.getString("en")
        val month = today.get(Calendar.MONTH) + 1

        var cropMode by remember(id) { mutableStateOf(prefs().getString("crop_mode_$id", "mature") ?: "mature") }
        var showPlantingWizard by remember { mutableStateOf(false) }
        var plantingWizard by remember(id) { mutableStateOf(PlantingWizardLogic.load(ctx, id)) }
        var plantingSteps by remember(id) { mutableStateOf(cropPlantingSteps(c)) }
        var showPlantingStepsEditor by remember { mutableStateOf(false) }
        var showAnnualPlanEditor by remember { mutableStateOf(false) }
        var planRevision by remember(id) { mutableIntStateOf(0) }
        val annualPlan = remember(id, planRevision) { cropPlan(c) }

        var fertSavedYears by remember(id) { mutableStateOf(prefs().getInt("fert_years_$id", -1)) }

        var full by rememberSaveable { mutableStateOf(false) }
        var low by remember { mutableStateOf(prefs().getBoolean("low_$id", false)) }
        var young by remember { mutableStateOf(prefs().getBoolean("young_$id", false)) }
        val owned = remember { mutableStateListOf<String>().apply { addAll(prefs().getStringSet("var_$id", emptySet())!!) } }

        var officialUpdateRevision by remember(id) { mutableIntStateOf(0) }
        val farmUpdates = remember(id, officialUpdateRevision) {
            FarmUpdateStore.all(ctx).filter { it.cropId == id }
        }
        val pendingFarmUpdates = farmUpdates.filter { it.status == "pending" }
        val officialOutbreaks = pendingFarmUpdates.filter { it.kind == "outbreak" }
        var officialUpdateToConfirm by remember { mutableStateOf<String?>(null) }
        var rollbackUpdateToConfirm by remember { mutableStateOf<String?>(null) }
        var treatmentProposalError by remember { mutableStateOf("") }
        var officialUpdateBusy by remember { mutableStateOf(false) }
        var newSymptom by remember { mutableStateOf("") }
        var adviceBusy by remember { mutableStateOf(false) }
        var adviceErr by remember { mutableStateOf("") }
        var savedAdvice by remember(id) { mutableStateOf(AgroBrain.getCropAdvice(ctx, id)) }
        var spacingSourceError by remember { mutableStateOf("") }
        LaunchedEffect(focusedUpdateId, pendingFarmUpdates) {
            if (!focusedUpdateId.isNullOrBlank() && pendingFarmUpdates.any { it.id == focusedUpdateId }) {
                officialUpdateToConfirm = focusedUpdateId
            }
            if (!focusedUpdateId.isNullOrBlank()) onUpdateHandled()
        }

        fun copyPlanArray(entries: List<JSONObject>): JSONArray =
            JSONArray().apply { entries.forEach { put(JSONObject(it.toString())) } }

        fun applyOfficialUpdate(update: FarmUpdate) {
            if (officialUpdateBusy) return
            officialUpdateBusy = true
            treatmentProposalError = ""
            scope.launch {
                try {
                    require(update.kind == "treatment") { "This update is informational and cannot change a crop plan." }
                    require(update.currentValue.isNotBlank() && update.proposedValue.isNotBlank()) {
                        "The update is missing a current or proposed treatment value."
                    }
                    val index = annualPlan.indexOfFirst { entry ->
                        entry.optInt("month") == update.month &&
                            (entry.optString("en").equals(update.entryKey, ignoreCase = true) ||
                                entry.optString("ar").equals(update.entryKey, ignoreCase = true))
                    }
                    require(index >= 0) { "The crop task no longer matches this update." }
                    val current = annualPlan[index].optString("activeIngredient").trim()
                    require(current.equals(update.currentValue, ignoreCase = true)) {
                        "The current treatment changed after this update was created."
                    }
                    require(update.sources.isNotEmpty()) { "This update has no official source report." }
                    val verifiedReports = withContext(Dispatchers.IO) {
                        update.sources.map { source ->
                            OfficialSourceRegistry.verifyReport(
                                ctx,
                                source.sourceId,
                                source.url,
                                source.publicationDate,
                                source.summary
                            )
                        }
                    }
                    val previousPlan = copyPlanArray(annualPlan)
                    val changedPlan = annualPlan.mapIndexed { row, entry ->
                        if (row != index) JSONObject(entry.toString())
                        else JSONObject(entry.toString())
                            .put("activeIngredient", update.proposedValue)
                            .put("verificationStatus", KnowledgeVerification.OFFICIAL_VERIFIED.name)
                            .put("sourceReports", JSONArray().apply {
                                verifiedReports.forEach { report ->
                                    put(JSONObject()
                                        .put("sourceId", report.sourceId)
                                        .put("sourceName", report.sourceName)
                                        .put("url", report.url)
                                        .put("publicationDate", report.publicationDate)
                                        .put("summary", report.summary)
                                        .put("verifiedAt", report.verifiedAt)
                                        .put("status", report.status.name))
                                }
                            })
                    }
                    val appliedPlan = copyPlanArray(changedPlan)
                    saveCropPlan(id, changedPlan)
                    if (!FarmUpdateStore.recordApplied(ctx, update.id, previousPlan, appliedPlan)) {
                        saveCropPlan(id, annualPlan)
                        throw IllegalStateException("The update could not be marked as applied; the original crop plan was restored.")
                    }
                    FarmLearningStore.record(ctx, id, "official update", "accepted after source review")
                    planRevision++
                    officialUpdateRevision++
                    onBrainUpdated()
                } catch (e: Exception) {
                    treatmentProposalError = e.localizedMessage ?: e.javaClass.simpleName
                } finally {
                    officialUpdateBusy = false
                    officialUpdateToConfirm = null
                }
            }
        }

        fun rollbackOfficialUpdate(update: FarmUpdate) {
            try {
                val currentPlan = copyPlanArray(annualPlan)
                val restored = FarmUpdateStore.rollbackPlan(ctx, update.id, currentPlan)
                    ?: throw IllegalStateException("The crop plan changed after approval; it was not overwritten.")
                val restoredEntries = (0 until restored.length()).mapNotNull { restored.optJSONObject(it) }
                saveCropPlan(id, restoredEntries)
                if (!FarmUpdateStore.decide(ctx, update.id, "rolled_back")) {
                    saveCropPlan(id, annualPlan)
                    throw IllegalStateException("Rollback status could not be saved; the current plan was restored.")
                }
                FarmLearningStore.record(ctx, id, "official update", "rolled back by farmer")
                planRevision++
                officialUpdateRevision++
                treatmentProposalError = ""
            } catch (e: Exception) {
                treatmentProposalError = e.localizedMessage ?: e.javaClass.simpleName
            } finally {
                rollbackUpdateToConfirm = null
            }
        }

        val updateForConfirmation = farmUpdates.firstOrNull { it.id == officialUpdateToConfirm }
        if (updateForConfirmation != null) {
            AlertDialog(
                onDismissRequest = { if (!officialUpdateBusy) officialUpdateToConfirm = null },
                title = { Text(tr("مراجعة تحديث موثق", "Review sourced update"), fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(updateForConfirmation.reason, style = MaterialTheme.typography.bodySmall)
                        Text(
                            tr("الحالي: ${updateForConfirmation.currentValue}", "Current: ${updateForConfirmation.currentValue}"),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            tr("المقترح: ${updateForConfirmation.proposedValue}", "Proposed: ${updateForConfirmation.proposedValue}"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold
                        )
                        updateForConfirmation.sources.forEach { source ->
                            Text(
                                "${source.sourceName} — ${source.publicationDate}: ${source.summary}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(
                            tr("لن يتغير شيء قبل ضغط الاعتماد. سيُعاد فحص المصدر ويُحفظ سجل لاسترجاع الخطة.", "Nothing changes until you approve. The source is re-checked and a rollback snapshot is saved."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    if (updateForConfirmation.kind == "treatment") {
                        Button(
                            enabled = !officialUpdateBusy,
                            onClick = { applyOfficialUpdate(updateForConfirmation) }
                        ) {
                            Text(if (officialUpdateBusy) tr("جارٍ التحقق...", "Checking...") else tr("فحص واعتماد", "Verify and apply"))
                        }
                    } else {
                        TextButton(
                            onClick = {
                                FarmUpdateStore.markRead(ctx, updateForConfirmation.id)
                                officialUpdateRevision++
                                officialUpdateToConfirm = null
                            }
                        ) { Text(tr("تمت المراجعة", "Mark reviewed")) }
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !officialUpdateBusy,
                        onClick = { officialUpdateToConfirm = null }
                    ) { Text(tr("إلغاء", "Cancel")) }
                }
            )
        }
        val updateToRollback = farmUpdates.firstOrNull { it.id == rollbackUpdateToConfirm }
        if (updateToRollback != null) {
            AlertDialog(
                onDismissRequest = { rollbackUpdateToConfirm = null },
                title = { Text(tr("استرجاع الخطة السابقة؟", "Restore the previous plan?")) },
                text = {
                    Text(
                        tr("سيتم الاسترجاع فقط إذا لم تتغير الخطة بعد اعتماد هذا التحديث.", "Rollback is allowed only if the plan has not changed since this update was applied.")
                    )
                },
                confirmButton = {
                    Button(onClick = { rollbackOfficialUpdate(updateToRollback) }) {
                        Text(tr("استرجاع", "Restore"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { rollbackUpdateToConfirm = null }) { Text(tr("إلغاء", "Cancel")) }
                }
            )
        }

        if (showPlantingStepsEditor) {
            PlantingStepsEditorDialog(
                initialSteps = plantingSteps,
                arabic = ar,
                onSave = { steps ->
                    saveCropPlantingSteps(id, steps)
                    plantingSteps = steps
                    showPlantingStepsEditor = false
                },
                onDismiss = { showPlantingStepsEditor = false }
            )
        }
        if (showAnnualPlanEditor) {
            AnnualPlanEditorDialog(
                initialEntries = annualPlan,
                arabic = ar,
                onSave = { entries ->
                    saveCropPlan(id, entries)
                    planRevision++
                    showAnnualPlanEditor = false
                },
                onDismiss = { showAnnualPlanEditor = false }
            )
        }

        var farm by remember(id) {
            mutableStateOf(
                Farm(
                    feddan = prefs().getString("area_f_$id", "1")!!,
                    kirat = prefs().getString("area_k_$id", "")!!,
                    trees = prefs().getString("trees_$id", "")!!,
                    tank = prefs().getString("tank_l_$id", "200")!!,
                    water = prefs().getString("water_l_$id", "300")!!
                )
            )
        }

        if (showPlantingWizard) {
            val initialWizard = plantingWizard.copy(areaFeddan = plantingWizard.areaFeddan ?: farm.area)
            PlantingWizardDialog(
                cropId = id,
                cropName = if (ar) cAr else cEn,
                initial = initialWizard,
                location = ctx.farmLocationOrLegacy(),
                arabic = ar,
                onDraftChanged = { state ->
                    plantingWizard = state
                    PlantingWizardLogic.save(ctx, id, state)
                },
                onCustomVarietyAdded = { variety ->
                    scope.launch {
                        val prompt = if (ar) {
                            "أعد مسودة قصيرة غير علاجية لصنف $variety من محصول $cAr. استخدم الموقع التقريبي ${ctx.farmLocationOrLegacy().aiRegionalContext(true)}. " +
                                "لا تخترع مسافات أو مواعيد أو معاملات؛ اذكر معلومة فقط مع رابط مصدر رسمي واضح، وإلا قل إن المعلومة غير متاحة. " +
                                "لا تذكر مبيداً أو دواءً أو جرعة أو فترة أمان."
                        } else {
                            "Draft a short non-treatment lookup note for $variety, crop $cEn, using ${ctx.farmLocationOrLegacy().aiRegionalContext(false)}. " +
                                "Do not invent spacing, timing, or treatments. Include a claim only with a clear official source URL; otherwise say the information is unavailable. " +
                                "Do not mention pesticides, medicines, dosage, or PHI."
                        }
                        val response = AiRouter.askText(ctx, prompt)
                        val draft = if (response.ok) PlantingGuidanceLogic.safeCustomVarietyNote(response.text) else null
                        val note = draft?.let {
                            tr("مسودة غير موثقة — لم يتم مطابقة المصدر: $it", "Unverified draft — source not matched: $it")
                        } ?: tr(
                            "لم يتوفر ملخص آمن قابل للتحقق؛ اسأل المشتل أو الإرشاد الزراعي.",
                            "No safe, verifiable note was available; ask a nursery or extension officer."
                        )
                        val saved = PlantingWizardLogic.load(ctx, id)
                        val updated = saved.copy(customVarietyNotes = saved.customVarietyNotes + (variety to note))
                        PlantingWizardLogic.save(ctx, id, updated)
                        plantingWizard = updated
                    }
                },
                onFinish = { state ->
                    val completed = state.copy(progress = (0 until PlantingWizardLogic.STEP_COUNT).toSet())
                    plantingWizard = completed
                    PlantingWizardLogic.save(ctx, id, completed)
                    cropMode = "planting"
                    save("crop_mode_$id", "planting")
                    showPlantingWizard = false
                },
                onDismiss = { showPlantingWizard = false }
            )
        }

        if (c.optBoolean("isSeasonalPlan")) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("خطة زراعة ومتابعة", "Planting and care plan"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(c.optString(if (ar) "seasonalPlanAr" else "seasonalPlanEn"), style = MaterialTheme.typography.bodySmall)
                    val spacing = c.optString(if (ar) "spacingAr" else "spacingEn")
                    val spacingVerified = c.optString("spacingVerificationStatus") == KnowledgeVerification.OFFICIAL_VERIFIED.name
                    if (spacing.isNotBlank() && spacingVerified) {
                        Text(
                            tr("المسافة الإرشادية: $spacing", "Suggested spacing: $spacing"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        val caveat = c.optString("spacingCaveatAr")
                        if (caveat.isNotBlank()) {
                            Text(caveat, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val source = c.optString("spacingSourceTitle")
                        if (source.isNotBlank()) {
                            Text(
                                tr("المصدر: $source", "Source: $source"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val sourceUrl = c.optString("spacingSourceUrl")
                            if (sourceUrl.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        try {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(sourceUrl)))
                                            spacingSourceError = ""
                                        } catch (e: Exception) {
                                            spacingSourceError = tr(
                                                "تعذر فتح المصدر: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                                "Could not open source: ${e.localizedMessage ?: e.javaClass.simpleName}"
                                            )
                                        }
                                    }
                                ) { Text(tr("فتح المصدر", "Open source")) }
                            }
                            if (spacingSourceError.isNotBlank()) {
                                Text(spacingSourceError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else {
                        Text(
                            tr(
                                "المسافة الزراعية غير معتمدة من مصدر رسمي داخل التطبيق؛ راجع مركز البحوث الزراعية أو المهندس المحلي قبل تحديد الكثافة.",
                                "Plant spacing has no officially verified in-app source; confirm with an agricultural research source or local agronomist before choosing density."
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        SegmentedBar(
            labels = listOf(
                tr("\uD83C\uDF33 شجر مثمر (خطة سنوية)", "\uD83C\uDF33 Mature Trees"),
                tr("\uD83C\uDF31 لسه هزرع (تأسيس)", "\uD83C\uDF31 New Planting")
            ),
            selectedIndex = if (cropMode == "mature") 0 else 1,
            onSelect = { idx ->
                val newMode = if (idx == 0) "mature" else "planting"
                cropMode = newMode
                save("crop_mode_$id", newMode)
            }
        )

        FarmCard(farm, c.getString(lang()), ar) {
            farm = it
            save("area_f_$id", it.feddan); save("area_k_$id", it.kirat)
            save("trees_$id", it.trees); save("tank_l_$id", it.tank); save("water_l_$id", it.water)
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF78350F).copy(alpha = 0.12f),
            border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("\uD83E\uDD1A التسميد الأرضي للتربة", "\uD83E\uDD1A Soil Fertilization"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                if (fertSavedYears < 0) {
                    Text(tr("سؤال مرة واحدة فقط: آخر مرة سمّدت الأرض سماد بلدي/أرضي كانت من كام سنة؟", "One-time setup: years since last soil manure?"), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to tr("أقل من سنة", "<1 yr"), 1 to tr("سنة", "1 yr"), 2 to tr("سنتين+", "2+ yrs")).forEach { (y, lbl) ->
                            FilterChip(false, {
                                fertSavedYears = y
                                prefs().edit().putInt("fert_years_$id", y).apply()
                            }, { Text(lbl) })
                        }
                    }
                } else {
                    Text(fertilizerRecommendation(fertSavedYears, month, ar), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { fertSavedYears = -1; prefs().edit().remove("fert_years_$id").apply() }) {
                        Text(tr("تحديث آخر ميعاد تسميد", "Update last fertilization"))
                    }
                }
            }
        }

        if (cropMode == "planting") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF1B5E3F).copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Color(0xFF3DA35D).copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("\uD83C\uDF31 مرشد تأسيس وزراعة $cAr", "\uD83C\uDF31 Planting wizard: $cEn"),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(typicalFruitingYears(id, ar), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    if (plantingWizard.areaFeddan != null) {
                        Text(
                            tr(
                                "المساحة: ${fmt(plantingWizard.areaFeddan!!, ar, 2)} فدان • ${plantingWizard.varieties.size} أصناف",
                                "Area: ${fmt(plantingWizard.areaFeddan!!, ar, 2)} feddan • ${plantingWizard.varieties.size} varieties"
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            listOf(
                                when (plantingWizard.soilType) {
                                    "clay" -> tr("طينية", "Clay")
                                    "sandy" -> tr("رملية", "Sandy")
                                    "mixed" -> tr("مختلطة", "Mixed")
                                    "unknown" -> tr("غير معروف", "Unknown")
                                    else -> ""
                                },
                                when (plantingWizard.drainage) {
                                    "good" -> tr("صرف جيد", "Good drainage")
                                    "average" -> tr("صرف متوسط", "Average drainage")
                                    "poor" -> tr("صرف ضعيف", "Poor drainage")
                                    "unknown" -> tr("الصرف غير معروف", "Drainage unknown")
                                    else -> ""
                                },
                                when (plantingWizard.salinity) {
                                    "unknown", "untested" -> tr("غير معروف / لا يوجد تحليل", "Unknown / not tested")
                                    "suspected" -> tr("اشتباه ملوحة", "Suspected salinity")
                                    "no_visible_signs" -> tr("لا توجد علامات ظاهرة", "No visible signs")
                                    else -> ""
                                },
                                when (plantingWizard.salinitySeverity) {
                                    "moderate" -> tr("تحليل: ملوحة متوسطة", "Lab: moderate salinity")
                                    "high" -> tr("تحليل: ملوحة عالية", "Lab: high salinity")
                                    else -> ""
                                },
                                when (plantingWizard.waterSource) {
                                    "nile" -> tr("مياه النيل", "Nile water")
                                    "well" -> tr("بئر", "Well")
                                    "mixed" -> tr("مياه مختلطة", "Mixed water")
                                    "unknown" -> tr("غير معروف", "Unknown")
                                    else -> ""
                                },
                                plantingWizard.plantingMonth?.let { PlantingMonthCatalog.monthName(it, ar) }
                                    ?: plantingWizard.plantingDate
                            ).filter(String::isNotBlank).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (PlantingGuidanceLogic.hasLabResult(plantingWizard)) {
                            Text(
                                "EC ${plantingWizard.salinityEc.ifBlank { "—" }} • TDS ${plantingWizard.salinityTds.ifBlank { "—" }} • pH ${plantingWizard.salinityPh}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        plantingWizard.varieties.forEachIndexed { index, variety ->
                            val areas = plantingWizard.varietyAreas.takeIf {
                                it.size == plantingWizard.varieties.size
                            } ?: PlantingWizardLogic.allocateArea(
                                plantingWizard.areaFeddan ?: farm.area,
                                plantingWizard.varieties.size
                            )
                            Text(
                                "${index + 1}. ${displayVarietyName(id, variety, ar)} — ${fmt(areas[index], ar, 2)} ${tr("فدان", "feddan")}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    Text(
                        tr(
                            "توزيع المساحة حسابي فقط. بيانات المسافات الحالية غير موثقة رسمياً، لذلك لا نقدّر عدد الشتلات.",
                            "Area shares are arithmetic only. Existing spacing data is not officially verified, so seedling counts are not estimated."
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { showPlantingWizard = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            if (plantingWizard.progress.isEmpty()) tr("ابدأ مرشد الزراعة", "Start planting wizard")
                            else tr("استكمل / عدّل المرشد", "Resume / edit wizard")
                        )
                    }
                }
            }
            return
        }

        officialOutbreaks.take(2).forEach { alert ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFFD97706).copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "\u26a0\ufe0f " + tr(
                            "تنبيه موثق من مصدر رسمي: ${alert.proposedValue.ifBlank { alert.reason }}",
                            "Officially sourced alert: ${alert.proposedValue.ifBlank { alert.reason }}"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFD97706),
                        style = MaterialTheme.typography.bodySmall
                    )
                    alert.sources.forEach { source ->
                        Text(
                            "${source.sourceName} • ${source.publicationDate}: ${source.summary}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        pendingFarmUpdates.filter { it.kind != "outbreak" }.forEach { update ->
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        when (update.kind) {
                            "treatment" -> tr("تحديث علاج من مصدر رسمي", "Official treatment update")
                            "withdrawal" -> tr("سحب / إيقاف منتج — راجع المصدر", "Product withdrawal — check source")
                            else -> tr("تحديث إرشادي من مصدر رسمي", "Official guidance update")
                        },
                        fontWeight = FontWeight.Bold,
                        color = if (update.kind == "withdrawal") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary
                    )
                    if (update.currentValue.isNotBlank()) {
                        Text(tr("الحالي: ${update.currentValue}", "Current: ${update.currentValue}"), style = MaterialTheme.typography.bodySmall)
                    }
                    if (update.proposedValue.isNotBlank()) {
                        Text(tr("المقترح: ${update.proposedValue}", "Proposed: ${update.proposedValue}"), style = MaterialTheme.typography.bodySmall)
                    }
                    if (update.reason.isNotBlank()) Text(update.reason, style = MaterialTheme.typography.bodySmall)
                    update.sources.forEach { source ->
                        Text(
                            "${source.sourceName} • ${source.publicationDate}: ${source.summary}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        TextButton(
                            onClick = {
                                if (OfficialSourceRegistry.isAllowedHttpsUrl(source.url)) {
                                    try {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(source.url)))
                                    } catch (e: Exception) {
                                        treatmentProposalError = tr(
                                            "تعذر فتح المصدر: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                            "Could not open source: ${e.localizedMessage ?: e.javaClass.simpleName}"
                                        )
                                    }
                                } else treatmentProposalError = tr("رابط المصدر غير موثوق.", "The source URL is not trusted.")
                            }
                        ) { Text(tr("فتح المصدر الرسمي", "Open official source")) }
                    }
                    Text(
                        tr("لا يتغير أي علاج تلقائياً. راجع المصدر والملصق وفترة الأمان مع مهندس زراعي.", "No treatment changes automatically. Review the source, label, and PHI with an agronomist."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (update.kind == "treatment") {
                            Button(
                                onClick = { officialUpdateToConfirm = update.id },
                                modifier = Modifier.weight(1f)
                            ) { Text(tr("مراجعة واعتماد", "Review and apply")) }
                        }
                        TextButton(
                            onClick = {
                                FarmUpdateStore.decide(ctx, update.id, "dismissed")
                                officialUpdateRevision++
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(tr("إخفاء", "Dismiss")) }
                    }
                }
            }
        }
        farmUpdates.filter { it.status == "applied" }.forEach { update ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("تحديث موثق مطبّق", "Sourced update applied"), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { rollbackUpdateToConfirm = update.id }) { Text(tr("تراجع", "Undo")) }
                }
            }
        }
        if (treatmentProposalError.isNotBlank()) {
            Text(treatmentProposalError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("\u2728 تحديث ذكي لأنسب رشة (نص قصير)", "\u2728 Smart Spray Suggestion (Low Tokens)"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = newSymptom,
                    onValueChange = { newSymptom = it },
                    label = { Text(tr("لاحظت عرض/مرض جديد بعد آخر رشة؟ (اختياري)", "New symptom noticed?")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !adviceBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    onClick = {
                        adviceBusy = true; adviceErr = ""
                        val temp = prefs().getString("w_temp", "") ?: ""
                        val wind = prefs().getString("w_wind", "") ?: ""
                        val alertTitles = officialOutbreaks.take(3).joinToString("، ") {
                            it.proposedValue.ifBlank { it.reason }
                        }
                        val recentLearned = FarmLearningStore.promptContext(ctx, id)
                        val locationContext = ctx.farmLocationOrLegacy().aiRegionalContext(true)
                        val prompt = "أنت خبير زراعي. $locationContext المحصول: $cAr. الشهر: $month. الجو الآن: حرارة ${temp}°C ورياح ${wind} كم/س. " +
                            (if (newSymptom.isNotBlank()) "عرض جديد لاحظته: $newSymptom. " else "") +
                            (if (alertTitles.isNotBlank()) "تنبيهات شائعة: $alertTitles. " else "") +
                            (if (recentLearned.isNotBlank()) "نتائج متابعة سابقة مؤكدة لهذه الأرض: $recentLearned. " else "") +
                            "أعد JSON فقط بالمفاتيح issue وaction وtiming وwarning. " +
                            "اذكر فحصاً ميدانياً أو إجراءً غير كيميائي آمناً فقط. لا تسمِّ مبيداً أو دواءً أو مادة فعالة ولا تذكر جرعة أو فترة أمان."
                        scope.launch {
                            val res = AiRouter.askText(ctx, prompt)
                            adviceBusy = false
                            if (res.ok) {
                                AgroBrain.saveCropAdvice(ctx, id, res.text)
                                AgroBrain.recordAiConsultation(ctx, cAr, newSymptom, res.text, res.providerUsed)
                                savedAdvice = AgroBrain.getCropAdvice(ctx, id)
                                AgroBrain.tryAutoSyncDrive(ctx)
                                onBrainUpdated()
                            } else {
                                val offline = AgroBrain.findOfflineAdvice(ctx, cAr, newSymptom, ar)
                                if (offline != null) savedAdvice = offline to System.currentTimeMillis()
                                else adviceErr = res.error
                            }
                        }
                    }
                ) { Text(if (adviceBusy) tr("جارٍ التحديث...", "Updating...") else tr("تحديث ذكي حسب الجو والشهر", "Smart Refresh Now")) }
                if (adviceErr.isNotBlank()) Text(adviceErr, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                savedAdvice?.let { (txt, ts) ->
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("آخر توصية (${AgroBrain.formatTime(ts)}):", "Last advice:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            StructuredSprayAdvice(txt, ar)
                        }
                    }
                }
            }
        }

        val varieties = c.optJSONArray("varieties") ?: JSONArray()
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (varieties.length() > 0) {
                    Text(tr("الأصناف الموجودة في الأرض:", "Varieties in plot:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in 0 until varieties.length()) {
                            val (vAr, vEn) = varieties.getString(i).split("|")
                            val sel = vEn in owned
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    if (sel) owned.remove(vEn) else owned.add(vEn)
                                    prefs().edit().putStringSet("var_$id", owned.toSet()).apply()
                                },
                                label = { Text(tr(vAr, vEn)) }
                            )
                        }
                    }
                }
                Text(tr("تصفية المهام:", "Task filters:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(low, { low = !low; prefs().edit().putBoolean("low_$id", low).apply() }, { Text(tr("ميزانية قليلة", "Low budget")) })
                    FilterChip(young, { young = !young; prefs().edit().putBoolean("young_$id", young).apply() }, { Text(stringResource(R.string.young)) })
                }
            }
        }

        val all = cropPlan(c) +
            c.optJSONArray("extras")?.objects().orEmpty().filter { it.optString("variety") in owned }
        val list = all.filter {
            it.optInt("month") == month && !(young && it.optBoolean("matureOnly")) &&
                !(low && it.optString("priority") != "essential")
        }

        Track(c.getString("icon"), month)
        OutlinedButton(
            onClick = { showAnnualPlanEditor = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(tr("تعديل الخطة السنوية (12 شهر)", "Edit annual plan (12 months)"))
        }

        list.forEach { key(id, it.optString("en")) { SprayCard(id, c.getString("icon"), it, farm, ar, low) } }
        MonthlyCarePanel(
            cropId = id,
            month = month,
            arabic = ar,
            savedTasks = list.map { it.optString(if (ar) "ar" else "en") }.filter(String::isNotBlank),
            salinitySeverity = plantingWizard.salinitySeverity,
            salinityConcern = plantingWizard.salinity
        )

        OutlinedButton(
            onClick = { full = !full },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(tr("الخطة كاملة (12 شهر)", "Full Plan (12 Months)") + if (full) " \u25b2" else " \u25bc", fontWeight = FontWeight.SemiBold)
        }

        if (full) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in 1..12) {
                    val items = all.filter {
                        it.optInt("month") == m && !(young && it.optBoolean("matureOnly")) &&
                            !(low && it.optString("priority") != "essential")
                    }
                    val isCurrent = m == month
                    val isPast = m < month
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth().alpha(if (isPast) 0.65f else 1f)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("شهر ${digits(m.toString(), ar)}", "Month $m"), fontWeight = FontWeight.Bold, color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                Text(
                                    when {
                                        isCurrent -> tr("الشهر الحالي", "Current")
                                        m > month -> "\uD83D\uDD12"
                                        else -> tr("منتهي", "Past")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (items.isEmpty()) {
                                Text(
                                    tr("لا يوجد رش وقائي روتيني — ركّز على الري والتسميد والخدمة.", "No routine preventive spray — focus on irrigation, nutrition, and field service."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                items.forEach {
                                    val isDone = prefs().getBoolean("done_${today.get(Calendar.YEAR)}_${id}_${m}_${it.optString("en")}", false)
                                    val mark = if (isDone) "\u2705" else if (isPast) tr("(لم يُسجّل)", "(not recorded)") else if (isCurrent) "\u23f3" else ""
                                    Text("\u2022 ${it.optString(lang())} $mark", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            MonthlyCarePanel(
                                cropId = id,
                                month = m,
                                arabic = ar,
                                savedTasks = items.map { it.optString(if (ar) "ar" else "en") }.filter(String::isNotBlank),
                                salinitySeverity = plantingWizard.salinitySeverity,
                                salinityConcern = plantingWizard.salinity
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.30f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                tr(
                    "\u26a0\ufe0f إرشادات عامة غير معتمدة: اتبع ملصق العبوة وفترة الأمان، وراجع مهندسًا زراعيًا.",
                    "\u26a0\ufe0f General unverified guidance: follow the product label and pre-harvest interval, and ask an agronomist."
                ),
                Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    @Composable
    private fun AnnualPlanEditorDialog(
        initialEntries: List<JSONObject>,
        arabic: Boolean,
        onSave: (List<JSONObject>) -> Unit,
        onDismiss: () -> Unit
    ) {
        var entries by remember(initialEntries) {
            mutableStateOf(initialEntries.map { JSONObject(it.toString()) })
        }
        val titleKey = if (arabic) "ar" else "en"
        val reasonKey = if (arabic) "whyAr" else "whyEn"

        fun updateEntry(index: Int, key: String, value: String) {
            val updated = entries.toMutableList()
            updated[index] = JSONObject(updated[index].toString()).put(key, value)
            entries = updated
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("تحرير الخطة السنوية", "Edit annual plan")) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        tr("أضف أو عدّل أو احذف مهام كل شهر. لا تضع جرعة أو خلط مبيد غير موثق.", "Add, edit, or remove monthly tasks. Do not enter unverified pesticide rates or tank mixes."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    for (month in 1..12) {
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr("الشهر ${digits(month.toString(), arabic)}", "Month $month"), fontWeight = FontWeight.Bold)
                                entries.withIndex().filter { it.value.optInt("month") == month }.forEach { indexed ->
                                    val index = indexed.index
                                    val entry = indexed.value
                                    OutlinedTextField(
                                        value = entry.optString(titleKey),
                                        onValueChange = { updateEntry(index, titleKey, it) },
                                        label = { Text(tr("المهمة أو الرشة", "Task or spray")) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = entry.optString(reasonKey),
                                        onValueChange = { updateEntry(index, reasonKey, it) },
                                        label = { Text(tr("السبب / ملاحظات", "Reason / notes")) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = entry.optString("activeIngredient"),
                                        onValueChange = { updateEntry(index, "activeIngredient", it) },
                                        label = { Text(tr("المادة الفعالة (إن وجدت)", "Active ingredient (if any)")) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    TextButton(
                                        onClick = { entries = entries.filterIndexed { itemIndex, _ -> itemIndex != index } },
                                        modifier = Modifier.align(Alignment.End)
                                    ) { Text(tr("حذف المهمة", "Remove task"), color = MaterialTheme.colorScheme.error) }
                                    HorizontalDivider()
                                }
                                TextButton(
                                    onClick = {
                                        entries = entries + JSONObject()
                                            .put("month", month)
                                            .put("ar", "")
                                            .put("en", "")
                                            .put("whyAr", "")
                                            .put("whyEn", "")
                                            .put("activeIngredient", "")
                                            .put("priority", "essential")
                                            .put("irrigation", "")
                                            .put("matureOnly", false)
                                    }
                                ) { Text(tr("＋ إضافة مهمة لهذا الشهر", "＋ Add a task for this month")) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cleaned = entries.mapNotNull { entry ->
                        val arText = entry.optString("ar").trim()
                        val enText = entry.optString("en").trim()
                        if (arText.isBlank() && enText.isBlank()) null
                        else JSONObject(entry.toString())
                            .put("ar", arText.ifBlank { enText })
                            .put("en", enText.ifBlank { arText })
                    }
                    onSave(cleaned)
                }) { Text(tr("حفظ الخطة", "Save plan")) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(tr("إلغاء", "Cancel")) }
            }
        )
    }

    @Composable
    private fun PlantingStepsEditorDialog(
        initialSteps: List<JSONObject>,
        arabic: Boolean,
        onSave: (List<JSONObject>) -> Unit,
        onDismiss: () -> Unit
    ) {
        var steps by remember(initialSteps) {
            mutableStateOf(initialSteps.map { JSONObject(it.toString()) })
        }
        val textKey = if (arabic) "ar" else "en"

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("تحرير خطوات التأسيس", "Edit establishment steps")) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    steps.forEachIndexed { index, step ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(
                                value = step.optString(textKey),
                                onValueChange = { value ->
                                    val updated = steps.toMutableList()
                                    updated[index] = JSONObject(step.toString()).put(textKey, value)
                                    steps = updated
                                },
                                label = { Text(tr("الخطوة ${index + 1}", "Step ${index + 1}")) },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { steps = steps.filterIndexed { stepIndex, _ -> stepIndex != index } }) {
                                Icon(Icons.Default.Delete, tr("حذف الخطوة", "Remove step"), tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            steps = steps + JSONObject()
                                .put("step", steps.size + 1)
                                .put("ar", "")
                                .put("en", "")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("إضافة خطوة", "Add step")) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val saved = steps.mapNotNull { step ->
                        val arText = step.optString("ar").trim()
                        val enText = step.optString("en").trim()
                        if (arText.isBlank() && enText.isBlank()) null
                        else JSONObject(step.toString())
                            .put("ar", arText.ifBlank { enText })
                            .put("en", enText.ifBlank { arText })
                    }.mapIndexed { index, step -> step.put("step", index + 1) }
                    onSave(saved)
                }) { Text(tr("حفظ الخطوات", "Save steps")) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(tr("إلغاء", "Cancel")) }
            }
        )
    }

    @Composable
    fun Track(icon: String, month: Int) {
        val day = today.get(Calendar.DAY_OF_MONTH)
        val days = today.getActualMaximum(Calendar.DAY_OF_MONTH)
        val f = (day.toFloat() / days).coerceIn(0.01f, 0.99f)
        val pct = (f * 100).roundToInt()
        val ar = lang() == "ar"

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr("الشهر ${digits(month.toString(), ar)} \u2014 يوم ${digits(day.toString(), ar)} من ${digits(days.toString(), ar)}", "Month $month, day $day of $days"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(color = Color(0xFF3DA35D).copy(alpha = 0.16f), shape = RoundedCornerShape(50)) {
                        Text(
                            "${digits(pct.toString(), ar)}%",
                            color = Color(0xFF4ADE80),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(f).height(10.dp).background(Brush.horizontalGradient(listOf(Color(0xFF1B5E3F), Color(0xFF4ADE80))), RoundedCornerShape(5.dp)))
                    AgroGlyph(agroGlyphTypeFromLegacy(icon), iconSize = 32.dp)
                    Box(Modifier.weight(1f - f).height(6.dp).background(Color.Gray.copy(alpha = 0.25f), RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}
