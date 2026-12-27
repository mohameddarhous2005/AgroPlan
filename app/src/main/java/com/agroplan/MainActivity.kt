package com.agroplan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

fun Context.prefs() = getSharedPreferences("agro", Context.MODE_PRIVATE)
fun Context.lang() = prefs().getString("lang", "ar")!!
fun Context.localized(): Context {
    val c = Configuration(resources.configuration)
    c.setLocale(Locale(lang())); c.setLayoutDirection(Locale(lang()))
    return createConfigurationContext(c)
}
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

fun String.num() = map { if (it.isDigit()) Character.getNumericValue(it).toString() else if (it == '\u066b') "." else it.toString() }.joinToString("").toDoubleOrNull() ?: 0.0

private fun decodeSampledBitmap(ctx: Context, uri: Uri, maxDim: Int = 960): Bitmap? {
    return try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        val maxSide = maxOf(opts.outWidth, opts.outHeight)
        while (maxSide / sample > maxDim * 2) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    } catch (_: Exception) {
        null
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
    // --- Winter Crops ---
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

    // --- Summer Crops ---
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
            if (ar) "خلط الكبريت مع الزيوت المعدنية بيسبب حرق شديد للورق والثمر. سيب فرق على الأقل 14–21 يوم بين الرشتين."
            else "Mixing sulfur with mineral oils causes severe leaf burn. Keep a 14–21 day gap.",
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
            if (ar) "\u26a0\ufe0f بحذر شديد" else "\u26a0\ufe0f Use with caution",
            if (ar) "استخدمه في الجو البارد فقط وبتركيزات خفيفة وبعد تجربة في جردل بره."
            else "Use only in cool weather, low rate, and run a jar test first.",
            Color(0xFFD97706)
        )
        else -> Triple(
            if (ar) "\u2705 غالباً متوافق (اعمل اختبار جردل)" else "\u2705 Likely compatible (jar test first)",
            if (ar) "مفيش تعارض شهير بين المادتين، بس دايماً راجع ملصق العبوة وجرّب كمية صغيرة في جردل قبل الخزان الكبير."
            else "No common conflict found. Always check the label and do a small jar test first.",
            Color(0xFF1B5E3F)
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

class MainActivity : ComponentActivity() {
    private var today by mutableStateOf(Calendar.getInstance())
    private var notifGranted by mutableStateOf(true)

    override fun onResume() {
        super.onResume()
        today = Calendar.getInstance()
        notifGranted = if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        notifGranted = if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val crops = JSONArray(assets.open("plans.json").bufferedReader().use { it.readText() }).objects()
        setContent {
            val scheme = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFF3DA35D), background = Color(0xFF0A110E), surface = Color(0xFF101A15))
            else lightColorScheme(primary = Color(0xFF1B5E3F), background = Color(0xFFF3F6F1), surface = Color(0xFFFFFFFF))
            MaterialTheme(colorScheme = scheme) { App(crops) }
        }
    }

    private fun tr(ar: String, en: String) = if (lang() == "ar") ar else en
    private fun save(k: String, v: String) = prefs().edit().putString(k, v).apply()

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

    private fun exportPrefsJson(): String {
        val out = JSONObject()
        prefs().all.forEach { (k, v) ->
            when (v) {
                is Set<*> -> out.put(k, JSONArray(v.toList()))
                else -> out.put(k, v)
            }
        }
        return out.toString(2)
    }

    private fun importPrefsJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw)
            val ed = prefs().edit()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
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

    @Composable
    fun NotificationGateCard() {
        var dismissed by remember { mutableStateOf(prefs().getBoolean("notif_gate_dismissed", false)) }
        if (Build.VERSION.SDK_INT < 33 || notifGranted || dismissed) return
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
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
                    Button(onClick = { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }) {
                        Text(tr("تفعيل", "Allow"))
                    }
                    TextButton(onClick = {
                        dismissed = true
                        prefs().edit().putBoolean("notif_gate_dismissed", true).apply()
                    }) {
                        Text(tr("لاحقاً", "Later"))
                    }
                }
            }
        }
    }

    @Composable
    fun CommandHero(crops: List<JSONObject>, regionId: String, onRegionChange: (Region) -> Unit, ledgerVersion: Int) {
        val ar = lang() == "ar"
        val region = regions.firstOrNull { it.id == regionId } ?: regions.first()
        var temp by remember { mutableStateOf(prefs().getString("w_temp", "")!!) }
        var wind by remember { mutableStateOf(prefs().getString("w_wind", "")!!) }
        var rain by remember { mutableStateOf(prefs().getString("w_rain", "")!!) }
        var showRegionPicker by remember { mutableStateOf(false) }

        LaunchedEffect(region.id) {
            withContext(Dispatchers.IO) {
                try {
                    val json = JSONObject(URL("https://api.open-meteo.com/v1/forecast?latitude=${region.lat}&longitude=${region.lon}&current=temperature_2m,wind_speed_10m,precipitation").readText())
                    val cur = json.getJSONObject("current")
                    val t = cur.getDouble("temperature_2m").toInt().toString()
                    val w = cur.getDouble("wind_speed_10m").toInt().toString()
                    val r = cur.getDouble("precipitation").toString()
                    save("w_temp", t); save("w_wind", w); save("w_rain", r)
                    withContext(Dispatchers.Main) { temp = t; wind = w; rain = r }
                } catch (_: Exception) { }
            }
        }

        val pulse by rememberInfiniteTransition(label = "live").animateFloat(
            0.35f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "alpha"
        )

        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val day = today.get(Calendar.DAY_OF_MONTH)
        var totalTasks = 0
        var doneTasks = 0
        crops.forEach { c ->
            val id = c.getString("id")
            val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
            val all = c.getJSONArray("plan").objects() + c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
            val mList = all.filter { it.getInt("month") == month }
            totalTasks += mList.size
            doneTasks += mList.count { prefs().getBoolean("done_${year}_${id}_${month}_${it.getString("en")}", false) }
        }

        val totalExpense = remember(ledgerVersion) {
            var sum = 0.0
            loadLedger().objects().forEach {
                if (it.optString("type") == "expense" && entryYear(it) == year) sum += it.optDouble("amount", 0.0)
            }
            sum
        }

        if (showRegionPicker) {
            AlertDialog(
                onDismissRequest = { showRegionPicker = false },
                title = { Text(tr("اختر منطقة الأرض للطقس", "Select farm region for weather")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        regions.forEach { r ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    onRegionChange(r)
                                    showRegionPicker = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (r.id == region.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
                            ) {
                                Text(tr(r.ar, r.en), Modifier.padding(12.dp), fontWeight = if (r.id == region.id) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                },
                confirmButton = { TextButton({ showRegionPicker = false }) { Text(tr("إغلاق", "Close")) } }
            )
        }

        Box(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF0A241A), Color(0xFF133B2A), Color(0xFF1B5E3F))))
                .border(1.dp, Color(0xFF4ADE80).copy(alpha = 0.35f), RoundedCornerShape(26.dp))
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        modifier = Modifier.clickable { showRegionPicker = true }
                    ) {
                        Text(
                            "\uD83D\uDCCD " + tr(region.ar, region.en),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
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
                    rainVal > 0.1 -> tr("استنى: احتمال مطر", "Hold: rain risk")
                    windVal > 15 -> tr("استنى: هوا شديد ($wind كم/س)", "Hold: high wind ($wind km/h)")
                    else -> tr("الجو مناسب للرش الآن", "Optimal spray window")
                }

                Surface(
                    color = (if (ok) Color(0xFF4ADE80) else Color(0xFFF87171)).copy(alpha = 0.16f),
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
                            Text(
                                "${digits(temp, ar)}\u00b0C | ${digits(wind, ar)} km/h",
                                color = Color(0xFFD1FAE5),
                                style = MaterialTheme.typography.labelMedium
                            )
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
        onClick: () -> Unit
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
            shape = RoundedCornerShape(18.dp),
            color = bgColor,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(icon, style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun DockButton(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
        Surface(
            modifier = modifier.clickable(onClick = onClick),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
        ) {
            Column(
                Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(icon, style = MaterialTheme.typography.headlineSmall)
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun OnboardingDialog(onFinish: () -> Unit) {
        var step by remember { mutableIntStateOf(0) }
        val steps = listOf(
            Triple(
                "\uD83C\uDF3F",
                tr("أهلاً بك في مزرعتي (AgroPlan)", "Welcome to AgroPlan"),
                tr("التطبيق ده رفيقك اليومي لإدارة الأرض: بيعرض حالة الطقس للرش، خطة كل محصول، المصروفات، وتوقعات المحاصيل الجديدة — وبيتعلم من كل تجربة ويحفظها أوفلاين.",
                    "Your daily farm companion: weather spray windows, crop schedules, ledger, seasonal planning, and an offline-first learning brain.")
            ),
            Triple(
                "\uD83C\uDFE0",
                tr("تبويب «الرئيسية»", "Home Tab"),
                tr("من هنا بتشوف ملخص الشهر وحالة الطقس المناسبة للرش فوراً، وتحته كل المحاصيل المسجّلة. اضغط على أي محصول عشان تشوف رشات الشهر، التحديث الذكي، والتنبيهات الوقائية.",
                    "View live weather, monthly progress, and all registered crops. Tap any crop for spray plans, smart refresh, and outbreak alerts.")
            ),
            Triple(
                "\uD83E\uDD16",
                tr("تبويب «الزراعة الذكية»", "Smart Farming Tab"),
                tr("فيه الكاميرا الذكية (صور النبات أو العبوة وتتعلم تلقائياً في عقل التطبيق)، ومحاصيل مصر (شتوي + صيفي) والموز مع توقّع الربحية عند شهر الحصاد، ورادار الأمراض.",
                    "Contains Smart Camera, Egypt winter/summer crops & banana tracker with harvest-month forecasts, and the Outbreak Radar.")
            ),
            Triple(
                "\uD83D\uDED2",
                tr("تبويب «المشتريات والسجل»", "Shopping & Records Tab"),
                tr("هنا قايمة مشتريات الشهر جاهزة للإرسال على واتساب، وسجل الرش وتقرير المهندس، ودفتر الحسابات والمصروفات وصافي الربح.",
                    "Access your monthly shopping list, spray history report for agronomists, and farm expense/profit ledger.")
            ),
            Triple(
                "\u2699\ufe0f",
                tr("زرار الإعدادات (الترس فوق)", "Settings Gear"),
                tr("حطّينا كل الإعدادات جوه الترس فوق عشان الشاشة تفضل هادية وواضحة: مفاتيح الذكاء الاصطناعي، ربط Google Drive والسيرفر المشترك لعقل AgroBrain، النسخ الاحتياطي، فحص الخلط، تجربة الإشعار، واللغة.",
                    "All settings live cleanly inside the top gear icon: AI Hub keys, AgroBrain Drive/server sync, backup, mix check, test alerts, and language.")
            )
        )
        val cur = steps[step]

        AlertDialog(
            onDismissRequest = onFinish,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${cur.first} ${cur.second}", fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(
                        progress = { (step + 1).toFloat() / steps.size.toFloat() },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
            },
            text = {
                Text(cur.third, style = MaterialTheme.typography.bodyMedium)
            },
            dismissButton = {
                TextButton(onClick = {
                    if (step > 0) step-- else onFinish()
                }) {
                    Text(if (step > 0) tr("السابق", "Back") else tr("تخطي", "Skip"))
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (step < steps.lastIndex) step++ else onFinish()
                }) {
                    Text(if (step < steps.lastIndex) tr("التالي", "Next") else tr("ابدأ الاستخدام", "Get Started"))
                }
            }
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SettingsSheet(
        brainVersion: Int,
        onAiSettings: () -> Unit,
        onBrain: () -> Unit,
        onMix: () -> Unit,
        onBackup: () -> Unit,
        onTestNotif: () -> Unit,
        onReplayTour: () -> Unit,
        onToggleLang: () -> Unit,
        onDismiss: () -> Unit
    ) {
        val brainStats = remember(brainVersion) { AgroBrain.getStats(this@MainActivity) }
        val modeLabel = if (AiRouter.getMode(this@MainActivity) == "auto")
            tr("تبديل تلقائي", "Auto")
        else tr("يدوي: ${AiRouter.getSelected(this@MainActivity)}", "Manual: ${AiRouter.getSelected(this@MainActivity)}")
        val used = AiRouter.getTodayUsage(this@MainActivity)
        val lim = AiRouter.getDailyLimit(this@MainActivity)

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    tr("\u2699\ufe0f الإعدادات والأدوات", "\u2699\ufe0f Settings & Tools"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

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
                    DockButton("\uD83E\uDDEA", tr("فحص الخلط", "Mix Check"), Modifier.weight(1f)) {
                        onDismiss(); onMix()
                    }
                    DockButton("\uD83D\uDCBE", tr("نسخ احتياطي", "Backup"), Modifier.weight(1f)) {
                        onDismiss(); onBackup()
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DockButton("\uD83D\uDD14", tr("تجربة إشعار", "Test Alert"), Modifier.weight(1f)) {
                        onDismiss(); onTestNotif()
                    }
                    DockButton("\uD83C\uDF10", tr("اللغة: عربي/EN", "Language"), Modifier.weight(1f)) {
                        onDismiss(); onToggleLang()
                    }
                }

                OutlinedButton(
                    onClick = { onDismiss(); onReplayTour() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(tr("\uD83C\uDF93 إعادة الجولة التعريفية بالتطبيق", "\uD83C\uDF93 Replay App Walkthrough"))
                }

                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("إغلاق", "Close"))
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun App(crops: List<JSONObject>) {
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        var homeTab by rememberSaveable { mutableIntStateOf(0) } // 0=Home, 1=Smart, 2=Shop & History
        var regionId by remember { mutableStateOf(prefs().getString("region_id", "sharqia") ?: "sharqia") }

        var showSettings by remember { mutableStateOf(false) }
        var showOnboarding by remember { mutableStateOf(!prefs().getBoolean("onboarding_done_v1", false)) }

        var showShop by remember { mutableStateOf(false) }
        var showLedger by remember { mutableStateOf(false) }
        var showBackup by remember { mutableStateOf(false) }
        var showHistory by remember { mutableStateOf(false) }
        var showMix by remember { mutableStateOf(false) }
        var showScanner by remember { mutableStateOf(false) }
        var showSeasonal by remember { mutableStateOf(false) }
        var showAiSettings by remember { mutableStateOf(false) }
        var showBrain by remember { mutableStateOf(false) }
        var ledgerVersion by remember { mutableIntStateOf(0) }
        var brainVersion by remember { mutableIntStateOf(0) }

        val crop = crops.firstOrNull { it.getString("id") == selected }
        BackHandler(crop != null) { selected = null }

        if (showOnboarding) {
            OnboardingDialog {
                prefs().edit().putBoolean("onboarding_done_v1", true).apply()
                showOnboarding = false
            }
        }
        if (showSettings) {
            SettingsSheet(
                brainVersion = brainVersion,
                onAiSettings = { showAiSettings = true },
                onBrain = { showBrain = true },
                onMix = { showMix = true },
                onBackup = { showBackup = true },
                onTestNotif = {
                    if (Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                    } else {
                        testFollowUpNow(this@MainActivity)
                    }
                },
                onReplayTour = { showOnboarding = true },
                onToggleLang = {
                    save("lang", if (lang() == "ar") "en" else "ar")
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
        if (showSeasonal) SeasonalSheet(onBrainUpdated = { brainVersion++ }) { showSeasonal = false }
        if (showAiSettings) AiSettingsDialog { showAiSettings = false }
        if (showBrain) BrainDialog(onChanged = { brainVersion++ }) { showBrain = false }

        Scaffold(topBar = {
            TopAppBar(
                title = { Text("\uD83C\uDF3F " + (crop?.getString(lang()) ?: stringResource(R.string.app)), fontWeight = FontWeight.Bold) },
                navigationIcon = { if (crop != null) TextButton({ selected = null }) { Text(tr("رجوع", "Back")) } },
                actions = {
                    IconButton({ showSettings = true }) {
                        Icon(Icons.Default.Settings, tr("الإعدادات", "Settings"))
                    }
                }
            )
        }) { pad ->
            Column(
                Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NotificationGateCard()
                CommandHero(crops, regionId, { r ->
                    regionId = r.id
                    save("region_id", r.id)
                }, ledgerVersion)

                if (crop == null) {
                    // Clean Top Tabs to declutter the home screen
                    val tabTitles = listOf(
                        tr("الرئيسية", "Home"),
                        tr("الزراعة الذكية", "Smart"),
                        tr("المشتريات والسجل", "Shop & Log")
                    )
                    TabRow(
                        selectedTabIndex = homeTab,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp))
                    ) {
                        tabTitles.forEachIndexed { idx, label ->
                            Tab(
                                selected = homeTab == idx,
                                onClick = { homeTab = idx },
                                text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge) }
                            )
                        }
                    }

                    when (homeTab) {
                        0 -> {
                            Text(
                                tr("المحاصيل المسجّلة", "Your Crops"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            crops.forEach { Block(it) { selected = it.getString("id") } }
                        }

                        1 -> {
                            val brainStats = remember(brainVersion) { AgroBrain.getStats(this@MainActivity) }
                            ActionBannerCard(
                                icon = "\uD83D\uDCF7",
                                title = tr("الكاميرا الذكية (تشخيص وتعلّم تلقائي)", "Smart Camera (AI + Auto-Learn)"),
                                subtitle = tr("صوّر النبات أو عبوة الدواء (حتى 8 صور) والنتيجة بتتحفظ في العقل للأوفلاين.", "Multi-photo scan saved to offline brain."),
                                bgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                onClick = { showScanner = true }
                            )
                            ActionBannerCard(
                                icon = "\uD83C\uDF31",
                                title = tr("محاصيل مصر (شتوي + صيفي) والموز", "Egypt Winter & Summer Crops + Banana"),
                                subtitle = tr("متابعة من الزراعة للجمع + توقّع أعلى زرعة ربحية في شهر الحصاد.", "Seed-to-harvest tracker + harvest-month forecast."),
                                bgColor = Color(0xFF1B5E3F).copy(alpha = 0.14f),
                                borderColor = Color(0xFF3DA35D).copy(alpha = 0.45f),
                                onClick = { showSeasonal = true }
                            )
                            ActionBannerCard(
                                icon = "\uD83E\uDDE0",
                                title = tr("رادار الأمراض وخبرات العقل (أوفلاين)", "Outbreak Radar & Offline Brain"),
                                subtitle = tr("خبرات محفوظة: ${brainStats.entriesCount} • تنبيهات وقائية: ${brainStats.alertsCount}", "Learned: ${brainStats.entriesCount} • Alerts: ${brainStats.alertsCount}"),
                                bgColor = Color(0xFF2D1B4E).copy(alpha = 0.16f),
                                borderColor = Color(0xFFA78BFA).copy(alpha = 0.55f),
                                onClick = { showBrain = true }
                            )
                        }

                        2 -> {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                DockButton("\uD83D\uDED2", tr("المشتريات", "Shopping"), Modifier.weight(1f)) { showShop = true }
                                DockButton("\uD83D\uDCCB", tr("سجل الرش", "Spray Log"), Modifier.weight(1f)) { showHistory = true }
                            }
                            ActionBannerCard(
                                icon = "\uD83D\uDCB0",
                                title = tr("الحسابات والمصروفات والأرباح", "Farm Ledger & Profit"),
                                subtitle = tr("تسجيل المصروفات والمبيعات، الدمج، وتقفيل حساب كل شهر أو سنة.", "Track expenses, sales, merge entries, and close reports."),
                                bgColor = MaterialTheme.colorScheme.surface,
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                onClick = { showLedger = true }
                            )
                        }
                    }
                } else {
                    key(selected, brainVersion) { Detail(crop, onBrainUpdated = { brainVersion++ }) }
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

        var alertCrop by remember { mutableStateOf("عام") }
        var alertTitle by remember { mutableStateOf("") }
        var alertPrev by remember { mutableStateOf("") }

        var syncUrl by remember { mutableStateOf(AgroBrain.getSyncUrl(ctx)) }
        var syncToken by remember { mutableStateOf(AgroBrain.getSyncToken(ctx)) }

        val stats = remember(refresh) { AgroBrain.getStats(ctx) }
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
                    AgroBrain.persistDrivePermission(ctx, uri)
                    val (ok, msg) = AgroBrain.writeToUri(ctx, uri)
                    busy = false
                    statusError = !ok
                    statusMsg = msg
                    refresh++; onChanged()
                }
            }
        }

        val openDriveLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                busy = true
                scope.launch {
                    AgroBrain.persistDrivePermission(ctx, uri)
                    val (ok, msg) = AgroBrain.readAndMergeFromUri(ctx, uri)
                    busy = false
                    statusError = !ok
                    statusMsg = msg
                    refresh++; onChanged()
                }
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
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(tab == 0, { tab = 0 }, { Text(tr("الخبرات (أوفلاين)", "Memory")) })
                        FilterChip(tab == 1, { tab = 1 }, { Text(tr("رادار الأمراض", "Outbreaks")) })
                        FilterChip(tab == 2, { tab = 2 }, { Text(tr("Drive والسيرفر", "Drive / Sync")) })
                    }

                    if (statusMsg.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = (if (statusError) Color(0xFFC93B3B) else Color(0xFF1B5E3F)).copy(alpha = 0.14f))) {
                            Text(statusMsg, Modifier.padding(8.dp), color = if (statusError) Color(0xFFC93B3B) else Color(0xFF1B5E3F), style = MaterialTheme.typography.bodySmall)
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
                                    style = MaterialTheme.typography.bodySmall, color = Color.Gray
                                )
                            } else {
                                entries.forEach { e ->
                                    OutlinedCard(Modifier.fillMaxWidth()) {
                                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("${e.crop} — ${e.disease}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                                Text(e.treatment, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    tr("المصدر: ${e.source}${if (e.provider.isNotBlank()) " (${e.provider})" else ""}",
                                                        "Source: ${e.source}"),
                                                    style = MaterialTheme.typography.labelSmall, color = Color.Gray
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    AgroBrain.deleteEntry(ctx, e.id)
                                                    refresh++; onChanged()
                                                },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, null, tint = Color(0xFFC93B3B), modifier = Modifier.size(16.dp))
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
                                    AgroBrain.addEntry(
                                        ctx,
                                        BrainEntry(
                                            id = UUID.randomUUID().toString(),
                                            crop = addCrop.trim(),
                                            disease = addDisease.trim().ifBlank { "ملاحظة ميدانية" },
                                            symptoms = addDisease.trim(),
                                            treatment = addTreatment.trim(),
                                            activeIngredient = "",
                                            source = "manual",
                                            provider = "",
                                            ts = System.currentTimeMillis()
                                        )
                                    )
                                    addCrop = ""; addDisease = ""; addTreatment = ""
                                    statusError = false
                                    statusMsg = tr("تم الحفظ في عقل التطبيق ✅", "Saved to AgroBrain ✅")
                                    scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                                    refresh++; onChanged()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(tr("حفظ الخبرة", "Save Lesson")) }
                        }

                        1 -> {
                            val month = today.get(Calendar.MONTH) + 1
                            Text(
                                tr("بيفحص الأمراض الموسمية أو غير المعتادة في مصر (زي سواد المانجا، تساقط اليوسفي، جفاف الأشجار المفاجئ) ويضيفها كملاحظة وقائية جوه كل محصول.",
                                    "Checks seasonal/emerging Egypt crop risks and attaches preventive banners to crops."),
                                style = MaterialTheme.typography.bodySmall, color = Color.Gray
                            )
                            Button(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    busy = true; statusMsg = ""
                                    val temp = prefs().getString("w_temp", "") ?: ""
                                    val prompt = "أنت مستشار وقاية نبات في مصر. الشهر الحالي: $month، الحرارة الحالية: ${temp}°C. " +
                                        "اذكر أهم 4 مخاطر أو أمراض متوقعة/حديثة أو قد تظهر في غير ميعادها بسبب تغير الجو في مصر هذا الشهر (مثل الهباب الأسود/سواد المانجا، تساقط ثمار اليوسفي/الموالح، جفاف/موت فروع مفاجئ، ندوة/بياض/تربس). " +
                                        "ارجع كل بند في سطر مستقل بهذا التنسيق الحرفي فقط بدون مقدمات:\n" +
                                        "ALERT||اسم المحصول بالعربية||عنوان المرض||إجراء الوقاية السريع||وصف مختصر"
                                    scope.launch {
                                        val res = AiRouter.askText(ctx, prompt)
                                        busy = false
                                        if (res.ok) {
                                            val count = AgroBrain.parseAndSaveOutbreaksFromAi(ctx, res.text, month)
                                            AgroBrain.tryAutoSyncDrive(ctx)
                                            statusError = false
                                            statusMsg = tr("تمت إضافة $count تنبيهات وقائية (عبر ${res.providerUsed})", "Added $count alerts via ${res.providerUsed}")
                                            refresh++; onChanged()
                                        } else {
                                            statusError = true
                                            statusMsg = res.error
                                        }
                                    }
                                }
                            ) {
                                Text(if (busy) tr("جارٍ فحص الأمراض...", "Scanning...") else tr("\uD83D\uDD0D تحديث رادار الأمراض بالـ AI", "\uD83D\uDD0D Check Outbreaks (AI)"))
                            }

                            alerts.forEach { a ->
                                OutlinedCard(
                                    Modifier.fillMaxWidth(),
                                    border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.6f))
                                ) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("\u26a0\ufe0f ${a.crop} — ${a.title}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, color = Color(0xFFD97706))
                                            if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.labelSmall)
                                            Text(tr("الوقاية: ${a.prevention}", "Prevention: ${a.prevention}"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                        }
                                        IconButton(
                                            onClick = {
                                                AgroBrain.deleteAlert(ctx, a.id)
                                                refresh++; onChanged()
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, null, tint = Color(0xFFC93B3B), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }

                            HorizontalDivider()
                            Text(tr("إضافة شكوى/مرض منتشر يدوياً:", "Add outbreak note manually:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            OutlinedTextField(alertCrop, { alertCrop = it }, label = { Text(tr("المحصول (أو «عام»)", "Crop (or 'عام')")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(alertTitle, { alertTitle = it }, label = { Text(tr("الظاهرة (مثال: تساقط يوسفي مفاجئ)", "Issue")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(alertPrev, { alertPrev = it }, label = { Text(tr("الإجراء الوقائي المقترح", "Preventive action")) }, modifier = Modifier.fillMaxWidth())
                            Button(
                                enabled = alertTitle.isNotBlank() && alertPrev.isNotBlank(),
                                onClick = {
                                    AgroBrain.addAlert(
                                        ctx,
                                        OutbreakAlert(
                                            id = UUID.randomUUID().toString(),
                                            crop = alertCrop.trim().ifBlank { "عام" },
                                            title = alertTitle.trim(),
                                            month = month,
                                            description = tr("بلاغ ميداني مسجل يدوياً — للوقاية.", "Manual field alert."),
                                            prevention = alertPrev.trim(),
                                            source = "manual",
                                            ts = System.currentTimeMillis()
                                        )
                                    )
                                    alertTitle = ""; alertPrev = ""
                                    scope.launch { AgroBrain.tryAutoSyncDrive(ctx) }
                                    statusError = false
                                    statusMsg = tr("تم حفظ التنبيه الوقائي ✅", "Alert saved ✅")
                                    refresh++; onChanged()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(tr("إضافة تنبيه وقائي", "Add Alert")) }
                        }

                        2 -> {
                            Text(tr("1) Google Drive (بدون OAuth):", "1) Google Drive Backup/Sync:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            Text(
                                tr("اختار Google Drive من مدير الملفات واعمل فولدر باسم AgroPlan_Brain واحفظ فيه ملف agro_brain_v1.json. التطبيق هيحتفظ بمكانه ويحدّثه بعد كل خبرة جديدة.",
                                    "Pick Google Drive in the file picker, create folder AgroPlan_Brain, and save agro_brain_v1.json."),
                                style = MaterialTheme.typography.bodySmall, color = Color.Gray
                            )
                            Button(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { createDriveLauncher.launch("agro_brain_v1.json") }
                            ) { Text(tr("\uD83D\uDCC2 إنشاء / ربط ملف جديد على Drive", "\uD83D\uDCC2 Create / Link Drive File")) }
                            OutlinedButton(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { openDriveLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            ) { Text(tr("\uD83D\uDCE5 فتح / استرجاع عقل من Drive", "\uD83D\uDCE5 Restore & Merge from Drive")) }
                            if (stats.driveLinked) {
                                Button(
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            val (ok, msg) = AgroBrain.writeToUri(ctx, Uri.parse(AgroBrain.getDriveUri(ctx)))
                                            busy = false
                                            statusError = !ok
                                            statusMsg = msg
                                            refresh++; onChanged()
                                        }
                                    }
                                ) { Text(tr("\u2601\ufe0f تحديث ملف Drive الآن", "\u2601\ufe0f Sync Drive Now")) }
                            }

                            HorizontalDivider()
                            Text(tr("2) سيرفر مشترك لكل الموبايلات (اختياري):", "2) Multi-phone Shared Server (Optional):"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            Text(
                                tr("لو حطيت نفس رابط السيرفر هنا على كل تليفون مثبّت عليه التطبيق، كلهم هيسحبوا ويدمجوا ويرفعوا لنفس العقل.",
                                    "Set the same HTTPS JSON endpoint on every phone to share one brain."),
                                style = MaterialTheme.typography.bodySmall, color = Color.Gray
                            )
                            OutlinedTextField(
                                value = syncUrl,
                                onValueChange = { syncUrl = it },
                                label = { Text("HTTPS Sync URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = syncToken,
                                onValueChange = { syncToken = it },
                                label = { Text(tr("رمز الحماية (اختياري)", "Bearer Token (optional)")) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    AgroBrain.saveSyncConfig(ctx, syncUrl, syncToken)
                                    busy = true
                                    scope.launch {
                                        val (ok, msg) = AgroBrain.syncWithServer(ctx)
                                        busy = false
                                        statusError = !ok
                                        statusMsg = msg
                                        refresh++; onChanged()
                                    }
                                }
                            ) { Text(if (busy) tr("جارٍ المزامنة...", "Syncing...") else tr("\uD83D\uDD04 حفظ ومزامنة مع السيرفر", "\uD83D\uDD04 Save & Sync Server")) }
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
        var geminiKey by remember { mutableStateOf(AiRouter.getKey(ctx, "gemini")) }
        var githubKey by remember { mutableStateOf(AiRouter.getKey(ctx, "github")) }
        var openRouterKey by remember { mutableStateOf(AiRouter.getKey(ctx, "openrouter")) }
        var mode by remember { mutableStateOf(AiRouter.getMode(ctx)) }
        var selected by remember { mutableStateOf(AiRouter.getSelected(ctx)) }
        var dailyLimitText by remember { mutableStateOf(AiRouter.getDailyLimit(ctx).toString()) }
        val used = AiRouter.getTodayUsage(ctx)
        val limit = dailyLimitText.toIntOrNull()?.coerceAtLeast(5) ?: AiRouter.getDailyLimit(ctx)
        val ratio = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)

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
                                color = if (ratio >= 0.8f) Color(0xFFC93B3B) else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                tr("هيجيلك إشعار تنبيه أول ما توصل 80% من الحد اليومي.", "Alert fires automatically at 80% of daily limit."),
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray
                            )
                        }
                    }

                    Text(tr("وضع التشغيل:", "Routing mode:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(mode == "auto", { mode = "auto" }, { Text(tr("تلقائي (يبدّل لوحده)", "Auto fallback")) })
                        FilterChip(mode == "manual", { mode = "manual" }, { Text(tr("يدوي", "Manual")) })
                    }

                    Text(tr("المزود الأساسي / المختار:", "Primary / selected provider:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected == "openrouter", { selected = "openrouter" }, { Text("OpenRouter") })
                        FilterChip(selected == "gemini", { selected = "gemini" }, { Text("Gemini") })
                        FilterChip(selected == "github", { selected = "github" }, { Text("GitHub") })
                    }

                    OutlinedTextField(
                        value = dailyLimitText,
                        onValueChange = { dailyLimitText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(tr("الحد اليومي للتنبيه (عدد الطلبات)", "Daily alert limit")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = openRouterKey,
                        onValueChange = { openRouterKey = it },
                        label = { Text("OpenRouter Key (sk-or-...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = geminiKey,
                        onValueChange = { geminiKey = it },
                        label = { Text("Gemini API Key (AIza...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = githubKey,
                        onValueChange = { githubKey = it },
                        label = { Text("GitHub Token (Models: Read)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        tr("يُنصح بوضع OpenRouter أساسياً مع وضع «تلقائي» عشان يرد فوراً ويبدّل لوحده لو أي سيرفر تاني ضغط أو فصل.",
                            "Keep OpenRouter primary with Auto mode for instant fallback."),
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    AiRouter.saveKey(ctx, "gemini", geminiKey)
                    AiRouter.saveKey(ctx, "github", githubKey)
                    AiRouter.saveKey(ctx, "openrouter", openRouterKey)
                    AiRouter.setMode(ctx, mode)
                    AiRouter.setSelected(ctx, selected)
                    AiRouter.setDailyLimit(ctx, dailyLimitText.toIntOrNull() ?: 40)
                    onDismiss()
                }) { Text(tr("حفظ", "Save")) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Cancel")) } }
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SeasonalSheet(onBrainUpdated: () -> Unit, onDismiss: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val ar = lang() == "ar"
        val currentMonth = today.get(Calendar.MONTH) + 1
        val daysToMarch = remember { daysUntilNextMarch() }

        var tab by remember { mutableIntStateOf(0) } // 0 = Winter, 1 = Summer, 2 = Banana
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
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E3F).copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, Color(0xFF3DA35D).copy(alpha = 0.4f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr("\uD83D\uDCC8 توقّع أعلى زرعة ربحية عند الجمع (العرض والطلب)", "\uD83D\uDCC8 AI Harvest-Month Profit Forecast"),
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            tr("بنحسب السعر المتوقع في شهر الحصاد نفسه (مثلاً لو زرعت في شهر $forecastMonth والزرعة تقعد 3 شهور، بنحلل سوق شهر ${harvestMonthFrom(forecastMonth, 90)}) مش سعر النهاردة.",
                                "Evaluates market conditions at the harvest month, not today's price."),
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray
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
                                val bananaNote = if (beforeMarchOnly) "ملاحظة مهمة: الأرض هتتجهز لغرس الموز في مارس، فالأفضل ترشيحات سريعة تخلص قبل مارس." else ""
                                val prompt = "أنت خبير اقتصاد زراعي مصري. التربة: طينية ومياه نيل (الشرقية/العاشر). أخطط للزراعة في شهر $forecastMonth. $bananaNote " +
                                    "قيّم المحاصيل بناءً على شهر الحصاد المتوقع لكل محصول (وليس سعر اليوم) باستخدام: " +
                                    "1) حجم إقبال المزارعين ومبيعات البذور/الشتلات (الإقبال المفرط = فائض معروض ورخص سعر عند الجمع). " +
                                    "2) الفجوة الموسمية وبداية/نهاية العروة. " +
                                    "3) قابلية التخزين أو التصدير مقابل سرعة التلف. " +
                                    "4) تكلفة المدخلات (تقاوي/سماد/عمالة) مقارنة بالعائد للفدان. " +
                                    "5) مخاطر الطقس في مصر في شهور النمو. " +
                                    (if (ledgerInfo.isNotBlank()) "سجل مبيعاتي/مصروفاتي الحقيقي: $ledgerInfo. " else "") +
                                    "رشّح أفضل 3 محاصيل فقط بإيجاز شديد مع ذكر شهر الجمع المتوقع وسبب التوقع وتحذير من محصول متوقع يكون معروضه كبير ورخيص."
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
                            Text(if (forecastBusy) tr("جارٍ حساب السوق عند الجمع...", "Forecasting...") else tr("\u2728 رشّح أفضل زرعة ربحية", "\u2728 Forecast Best Crop"))
                        }
                        if (forecastErr.isNotBlank()) {
                            Text(forecastErr, color = Color(0xFFC93B3B), style = MaterialTheme.typography.labelSmall)
                        }
                        if (savedForecast != null) {
                            Text(
                                tr("آخر توقع (زراعة شهر ${savedForecast.first} — ${AgroBrain.formatTime(savedForecast.third)}):",
                                    "Last forecast (Plant M${savedForecast.first}):"),
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary
                            )
                            Text(savedForecast.second, style = MaterialTheme.typography.bodySmall)
                            Text(
                                tr("تنبيه: ده تقدير موسمي ذكي؛ اسأل تجار البذور وسوق الجملة المحلي قبل زراعة مساحة كبيرة.",
                                    "Note: seasonal estimate — verify locally with seed/wholesale dealers."),
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray
                            )
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(tab == 0, { tab = 0; query = "" }, { Text(tr("الشتاء", "Winter"), maxLines = 1) }, modifier = Modifier.weight(1f))
                    FilterChip(tab == 1, { tab = 1; query = "" }, { Text(tr("الصيف", "Summer"), maxLines = 1) }, modifier = Modifier.weight(1f))
                    FilterChip(tab == 2, { tab = 2 }, { Text(tr("الموز", "Banana"), maxLines = 1) }, modifier = Modifier.weight(1f))
                }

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
                    Text(
                        tr("عدد المحاصيل: ${filteredCrops.size} — اضغط «بدء الزراعة اليوم» لمتابعة كل مرحلة حتى الجمع.",
                            "Showing ${filteredCrops.size} crops — tap Start Today to track every stage."),
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray
                    )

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

                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("${fc.icon} ${if (ar) fc.ar else fc.en}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                        Text(
                                            tr("الدورة: ~${digits(fc.days.toString(), ar)} يوم", "~${fc.days} d"),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        tr("لو زرعت اليوم ← الجمع المتوقع: شهر ${digits(expectedHarvestM.toString(), ar)}${if (fitsBeforeMarch) " ✅ (يلحق قبل مارس)" else ""}",
                                            "Plant today → est. harvest month $expectedHarvestM"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (fitsBeforeMarch) Color(0xFF1B5E3F) else Color.Gray
                                    )
                                    Text(if (ar) fc.tipAr else fc.tipEn, style = MaterialTheme.typography.bodySmall)

                                    if (startTs > 0L) {
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))
                                        )
                                        Text(
                                            tr("المرحلة الحالية: ${cropStage(elapsed, fc.days, true)}", "Stage: ${cropStage(elapsed, fc.days, false)}"),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                if (remaining == 0) tr("\u2705 جاهز للجمع دلوقتي!", "\u2705 Ready to harvest!")
                                                else tr("يوم ${digits(elapsed.toString(), ar)} من ${digits(fc.days.toString(), ar)} (فاضل ${digits(remaining.toString(), ar)} يوم)",
                                                    "Day $elapsed / ${fc.days} ($remaining left)"),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (remaining == 0) Color(0xFF1B5E3F) else MaterialTheme.colorScheme.primary
                                            )
                                            TextButton(onClick = {
                                                prefs().edit().remove(startKey).apply()
                                                refreshTick++
                                            }) { Text(tr("تصفير", "Reset")) }
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                prefs().edit().putLong(startKey, System.currentTimeMillis()).apply()
                                                refreshTick++
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(tr("بدء الزراعة اليوم", "Start Today")) }
                                    }

                                    OutlinedButton(
                                        enabled = adviceBusyId != fc.id,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            adviceBusyId = fc.id
                                            val temp = prefs().getString("w_temp", "") ?: ""
                                            val stageStr = if (startTs > 0L) "يوم $elapsed (${cropStage(elapsed, fc.days, true)})" else "تجهيز قبل الزراعة"
                                            val prompt = "نصيحة زراعية مختصرة جداً (3 سطور) لمحصول ${fc.ar} في مصر. " +
                                                "الحالة: $stageStr. أرض طينية ومياه نيل. شهر $currentMonth. حرارة: ${temp}°C. " +
                                                "أهم توصية ري وتسميد ووقاية دلوقتي."
                                            scope.launch {
                                                val res = AiRouter.askText(ctx, prompt)
                                                adviceBusyId = null
                                                if (res.ok) {
                                                    AgroBrain.saveCropAdvice(ctx, "crop_${fc.id}", res.text)
                                                    adviceMapText = adviceMapText + (fc.id to res.text)
                                                    AgroBrain.tryAutoSyncDrive(ctx)
                                                    onBrainUpdated()
                                                } else {
                                                    val fallback = AgroBrain.getCropAdvice(ctx, "crop_${fc.id}")?.first ?: res.error
                                                    adviceMapText = adviceMapText + (fc.id to fallback)
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            if (adviceBusyId == fc.id) tr("جارٍ التوصية...", "Asking AI...")
                                            else tr("\u2728 استشارة ري/رعاية بالـ AI (نص قصير)", "\u2728 AI Care Tip")
                                        )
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
                    Text(
                        tr("جدول تجهيز وزراعة الموز (8 أسابيع — هدف مارس):", "Banana planting prep (8 weeks — March target):"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    LinearProgressIndicator(
                        progress = { doneWeeks.toFloat() / bananaPlantingWeeks.size.toFloat() },
                        modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Text(
                        tr("مكتمل ${digits(doneWeeks.toString(), ar)} من ${digits(bananaPlantingWeeks.size.toString(), ar)} أسابيع",
                            "$doneWeeks / ${bananaPlantingWeeks.size} weeks completed"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary
                    )

                    key(refreshTick) {
                        bananaPlantingWeeks.forEach { bw ->
                            val wKey = "banana_w_${bw.week}"
                            val checked = prefs().getBoolean(wKey, false)
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    prefs().edit().putBoolean(wKey, !checked).apply()
                                    refreshTick++
                                },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (checked) Color(0xFF1B5E3F).copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(1.dp, if (checked) Color(0xFF3DA35D) else Color.Gray.copy(alpha = 0.25f))
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = {
                                            prefs().edit().putBoolean(wKey, it).apply()
                                            refreshTick++
                                        }
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            tr("أسبوع ${digits(bw.week.toString(), ar)}: ${bw.arTitle}", "Week ${bw.week}: ${bw.enTitle}"),
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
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
        var mode by remember { mutableIntStateOf(0) } // 0 = Bottle, 1 = Tree
        var treeCheckMode by remember { mutableIntStateOf(0) } // 0 = Diagnosis, 1 = Verify spray success
        var activeSlot by remember { mutableIntStateOf(0) }
        var userNote by remember { mutableStateOf("") }

        val bottlePhotos = remember { mutableStateListOf<Bitmap?>(null, null, null) }
        val treePhotos = remember { mutableStateListOf<Bitmap>() }

        var aiBusy by remember { mutableStateOf(false) }
        var aiAnswer by remember { mutableStateOf("") }
        var aiProvider by remember { mutableStateOf("") }
        var aiError by remember { mutableStateOf("") }
        var offlineMatches: List<BrainEntry> by remember { mutableStateOf(emptyList<BrainEntry>()) }

        val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
            if (bmp != null) {
                if (mode == 0) {
                    bottlePhotos[activeSlot] = bmp
                } else if (treePhotos.size < maxTreePhotos) {
                    treePhotos.add(bmp)
                }
                aiAnswer = ""; aiError = ""; offlineMatches = emptyList()
            }
        }

        val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            if (uris.isNotEmpty()) {
                val remaining = maxTreePhotos - treePhotos.size
                uris.take(remaining.coerceAtLeast(0)).forEach { uri ->
                    decodeSampledBitmap(ctx, uri)?.let { bmp ->
                        treePhotos.add(bmp)
                    }
                }
                aiAnswer = ""; aiError = ""; offlineMatches = emptyList()
            }
        }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(tr("\uD83D\uDCF7 الكاميرا الذكية (AI + العقل)", "\uD83D\uDCF7 Smart Camera (AI)")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = mode == 0,
                            onClick = { mode = 0; aiAnswer = ""; aiError = ""; offlineMatches = emptyList() },
                            label = { Text(tr("فحص عبوة الدواء", "Bottle Check")) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = mode == 1,
                            onClick = { mode = 1; aiAnswer = ""; aiError = ""; offlineMatches = emptyList() },
                            label = { Text(tr("فحص الأشجار", "Trees Scan")) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (mode == 0) {
                        val labels = listOf(
                            tr("الوش الأمامي", "Front"),
                            tr("الخلف والصلاحية", "Back / Expiry"),
                            tr("الختم / الباركود", "Seal / Barcode")
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            labels.forEachIndexed { idx, lbl ->
                                val bmp = bottlePhotos[idx]
                                Box(
                                    Modifier.weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                        .clickable {
                                            activeSlot = idx
                                            cameraLauncher.launch(null)
                                        }
                                        .padding(6.dp)
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (bmp != null) {
                                            Image(bmp.asImageBitmap(), null, Modifier.height(60.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                                        } else {
                                            Text("\uD83D\uDCF8", style = MaterialTheme.typography.titleLarge)
                                        }
                                        Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (bmp != null) {
                                        Box(
                                            Modifier.align(Alignment.TopEnd)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFC93B3B))
                                                .clickable {
                                                    bottlePhotos[idx] = null
                                                    aiAnswer = ""; aiError = ""
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("\u2715", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = treeCheckMode == 0,
                                onClick = { treeCheckMode = 0; aiAnswer = ""; aiError = "" },
                                label = { Text(tr("تشخيص عام", "Diagnose"), maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = treeCheckMode == 1,
                                onClick = { treeCheckMode = 1; aiAnswer = ""; aiError = "" },
                                label = { Text(tr("تأكيد نجاح الدواء", "Verify Spray"), maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = treePhotos.size < maxTreePhotos,
                                onClick = { cameraLauncher.launch(null) },
                                modifier = Modifier.weight(1f)
                            ) { Text(tr("\uD83D\uDCF8 كاميرا", "\uD83D\uDCF8 Camera"), maxLines = 1) }
                            OutlinedButton(
                                enabled = treePhotos.size < maxTreePhotos,
                                onClick = { galleryLauncher.launch("image/*") },
                                modifier = Modifier.weight(1f)
                            ) { Text(tr("\uD83D\uDDBC المعرض", "\uD83D\uDDBC Gallery"), maxLines = 1) }
                        }

                        if (treePhotos.isEmpty()) {
                            Box(
                                Modifier.fillMaxWidth().height(90.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                    .clickable { cameraLauncher.launch(null) },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("\uD83C\uDF33 \uD83D\uDCF8", style = MaterialTheme.typography.headlineSmall)
                                    Text(tr("تقدر تصوّر أكتر من شجرة (لحد 8 صور)", "Add up to 8 tree photos"), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    tr("الصور المضافة: ${treePhotos.size} / $maxTreePhotos", "Photos: ${treePhotos.size} / $maxTreePhotos"),
                                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold
                                )
                                TextButton(onClick = { treePhotos.clear(); aiAnswer = ""; aiError = "" }) {
                                    Text(tr("مسح الكل", "Clear all"))
                                }
                            }
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                treePhotos.forEachIndexed { idx, bmp ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(Modifier.size(82.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))) {
                                            Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                            Box(
                                                Modifier.align(Alignment.TopEnd)
                                                    .padding(3.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFC93B3B))
                                                    .clickable {
                                                        treePhotos.removeAt(idx)
                                                        aiAnswer = ""; aiError = ""
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("\u2715", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        Text(tr("صورة ${idx + 1}", "#${idx + 1}"), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = userNote,
                        onValueChange = { userNote = it },
                        label = { Text(tr("ملاحظة/اسم النبات أو العرض (مفيد للأوفلاين)", "Plant / symptom note (helps offline)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val photosToSend = if (mode == 0) bottlePhotos.filterNotNull() else treePhotos.toList()
                    Button(
                        enabled = photosToSend.isNotEmpty() && !aiBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            aiBusy = true; aiAnswer = ""; aiError = ""; offlineMatches = emptyList()
                            val noteSuffix = if (userNote.isNotBlank()) " ملاحظة المستخدم: $userNote." else ""
                            val footer = "\n\nوفي آخر الرد اكتب 4 سطور بالضبط للتخزين التلقائي:\nCROP: اسم النبات أو العبوة\nDISEASE: المرض أو الحالة\nACTIVE: المادة الفعالة إن وجدت\nTREATMENT: العلاج المختصر"
                            val prompt = when {
                                mode == 0 -> "أنت خبير زراعي مصري. مرفق ${photosToSend.size} صورة لنفس عبوة المبيد/الدواء الزراعي.$noteSuffix اجمع التفاصيل وجاوب بإيجاز: 1) اسم المنتج والمادة الفعالة وتاريخ الصلاحية. 2) هل العبوة مطمئنة ولا فيها علامات شك. 3) نصيحة سريعة قبل الاستخدام.$footer"
                                treeCheckMode == 1 -> "أنت خبير أمراض نبات في مصر. مرفق ${photosToSend.size} صورة بعد علاج/رشة.$noteSuffix جاوب بإيجاز: 1) نوع النبات. 2) حالة كل صورة وهل في تعافي أم لا. 3) التقييم النهائي لنجاح الدواء (ناجح/تحسن جزئي/فشل).$footer"
                                else -> "أنت خبير أمراض نبات في مصر. مرفق ${photosToSend.size} صورة لنباتات/أشجار.$noteSuffix جاوب بإيجاز: 1) نوع النبات المتوقع. 2) المرض أو الآفة أو نقص العناصر المحتمل. 3) العلاج أو الوقاية السريعة (مع التنبيه بمراجعة مهندس زراعي).$footer"
                            }
                            scope.launch {
                                val res = AiRouter.askVisionMulti(ctx, prompt, photosToSend)
                                aiBusy = false
                                if (res.ok) {
                                    val modeLbl = if (mode == 0) "فحص عبوة" else if (treeCheckMode == 1) "تأكيد علاج" else "تشخيص نبات"
                                    aiAnswer = AgroBrain.recordAiDiagnosis(ctx, modeLbl, userNote, res.text, res.providerUsed)
                                    aiProvider = res.providerUsed
                                    AgroBrain.tryAutoSyncDrive(ctx)
                                    onBrainUpdated()
                                } else {
                                    aiError = res.error
                                    if (userNote.isNotBlank()) {
                                        offlineMatches = AgroBrain.searchLocal(ctx, userNote, 3)
                                    }
                                }
                            }
                        }
                    ) {
                        Text(
                            if (aiBusy) tr("جارٍ تحليل ${photosToSend.size} صور...", "Analyzing ${photosToSend.size} photos...")
                            else tr("\u2728 تحليل ذكي (${photosToSend.size} صور)", "\u2728 Analyze (${photosToSend.size} photos)")
                        )
                    }

                    if (aiError.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFC93B3B).copy(alpha = 0.14f))) {
                            Text(tr("تعذّر التحليل أونلاين:\n• ", "AI unavailable:\n• ") + aiError, Modifier.padding(10.dp), color = Color(0xFFC93B3B), style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    if (offlineMatches.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2D1B4E).copy(alpha = 0.18f))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(tr("\uD83E\uDDE0 أقرب خبرات محفوظة في عقل التطبيق (أوفلاين):", "\uD83E\uDDE0 Offline Brain Matches:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                offlineMatches.forEach { m ->
                                    Text("\u2022 ${m.crop} — ${m.disease}: ${m.treatment}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    if (aiAnswer.isNotBlank()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E3F).copy(alpha = 0.14f))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(tr("النتيجة (عبر $aiProvider) • تم الحفظ في العقل \uD83E\uDDE0:", "Result ($aiProvider) • Learned:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                Text(aiAnswer, style = MaterialTheme.typography.bodySmall)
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
    private fun ShoppingSheet(crops: List<JSONObject>, onDismiss: () -> Unit) {
        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val lines = remember {
            val out = mutableListOf<String>()
            crops.forEach { c ->
                val id = c.getString("id")
                val cName = c.getString(lang())
                val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
                val all = c.getJSONArray("plan").objects() + c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
                all.filter { it.getInt("month") == month && it.getString("activeIngredient").isNotEmpty() }.forEach { t ->
                    val isDone = prefs().getBoolean("done_${year}_${id}_${month}_${t.getString("en")}", false)
                    if (!isDone) {
                        out.add("\u2022 $cName: ${t.getString(lang())} (${t.getString("activeIngredient")})")
                    }
                }
            }
            out
        }
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.padding(20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("\uD83D\uDED2 قايمة مشتريات شهر $month", "\uD83D\uDED2 Shopping List \u2014 Month $month"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (lines.isEmpty()) {
                    Text(tr("كل رشات الشهر ده متسجلة كمكتملة أو مفيش رشات مطلوبة.", "No pending sprays left for this month."))
                } else {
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
                val all = c.getJSONArray("plan").objects() + c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
                for (m in 1..12) {
                    all.filter { it.getInt("month") == m }.forEach { t ->
                        val isDone = prefs().getBoolean("done_${year}_${id}_${m}_${t.getString("en")}", false)
                        if (isDone) {
                            val ai = t.optString("activeIngredient", "")
                            val aiPart = if (ai.isNotEmpty()) " ($ai)" else ""
                            out.add(tr("شهر $m \u2022 $cName: ${t.getString(lang())}$aiPart", "Month $m \u2022 $cName: ${t.getString(lang())}$aiPart"))
                        }
                    }
                }
            }
            out
        }
        val yearExp = remember {
            loadLedger().objects().filter { it.optString("type") == "expense" && entryYear(it) == year }.sumOf { it.optDouble("amount", 0.0) }
        }
        val yearRev = remember {
            loadLedger().objects().filter { it.optString("type") == "income" && entryYear(it) == year }.sumOf { it.optDouble("amount", 0.0) }
        }

        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(tr("\uD83D\uDCCB سجل الرش وتقرير المهندس ($year)", "\uD83D\uDCCB Spray History & Report ($year)"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (records.isEmpty()) {
                    Text(tr("لسه مفيش رشات متسجلة كمكتملة في سنة $year.", "No completed sprays recorded in $year yet."))
                } else {
                    records.forEach { Text("\u2705 $it", style = MaterialTheme.typography.bodyMedium) }
                }
                HorizontalDivider()
                Text(
                    tr("ملخص مالي للسنة: مصروفات ${fmt(yearExp, ar, 0)} ج | مبيعات ${fmt(yearRev, ar, 0)} ج | صافي ${fmt(yearRev - yearExp, ar, 0)} ج",
                        "Year totals: Exp ${fmt(yearExp, ar, 0)} | Sales ${fmt(yearRev, ar, 0)} | Net ${fmt(yearRev - yearExp, ar, 0)} EGP"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = {
                        val header = tr("تقرير AgroPlan للمهندس الزراعي (سنة $year):\n", "AgroPlan Agronomist Report ($year):\n")
                        val body = if (records.isEmpty()) tr("لا توجد رشات مسجلة بعد.", "No sprays recorded yet.")
                        else records.joinToString("\n") { "\u2022 $it" }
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
                    Text(tr("المادة الأولى:", "First material:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        mixMaterials.forEach { (id, labels) ->
                            FilterChip(matA == id, { matA = id }, { Text(if (ar) labels.first else labels.second) })
                        }
                    }
                    Text(tr("المادة التانية:", "Second material:"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        mixMaterials.forEach { (id, labels) ->
                            FilterChip(matB == id, { matB = id }, { Text(if (ar) labels.first else labels.second) })
                        }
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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun LedgerSheet(crops: List<JSONObject>, onChanged: () -> Unit, onDismiss: () -> Unit) {
        val ar = lang() == "ar"
        val currentYear = today.get(Calendar.YEAR)
        var entries by remember { mutableStateOf(loadLedger().objects()) }
        var selectedYear by remember { mutableIntStateOf(currentYear) }
        var selectedMonth by remember { mutableIntStateOf(0) }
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

        val years = remember(entries) {
            (entries.map { entryYear(it) } + currentYear).distinct().sortedDescending()
        }
        val filtered = entries.mapIndexed { idx, obj -> idx to obj }
            .filter { (_, obj) ->
                (selectedYear == 0 || entryYear(obj) == selectedYear) &&
                    (selectedMonth == 0 || entryMonth(obj) == selectedMonth)
            }

        val totalExp = filtered.filter { it.second.optString("type") == "expense" }.sumOf { it.second.optDouble("amount", 0.0) }
        val totalRev = filtered.filter { it.second.optString("type") == "income" }.sumOf { it.second.optDouble("amount", 0.0) }
        val profit = totalRev - totalExp

        if (editingIndex != null) {
            AlertDialog(
                onDismissRequest = { editingIndex = null },
                title = { Text(tr("تعديل العملية", "Edit Entry")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(editIsExpense, { editIsExpense = true }, { Text(tr("مصروف", "Expense")) })
                            FilterChip(!editIsExpense, { editIsExpense = false }, { Text(tr("بيع / إنتاج", "Sale")) })
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            crops.forEach { c ->
                                val cid = c.getString("id")
                                FilterChip(editCrop == cid, { editCrop = cid }, { Text(c.getString("icon") + " " + c.getString(lang())) })
                            }
                        }
                        OutlinedTextField(editTitle, { editTitle = it }, label = { Text(tr("البيان / الاسم", "Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            editAmount, { editAmount = it },
                            label = { Text(tr("المبلغ (ج.م)", "Amount (EGP)")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = editAmount.num() > 0,
                        onClick = {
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
                        }
                    ) { Text(tr("حفظ التعديل", "Save")) }
                },
                dismissButton = { TextButton({ editingIndex = null }) { Text(tr("إلغاء", "Cancel")) } }
            )
        }

        if (showMergeDialog && selectedForMerge.size >= 2) {
            val mergeObjs = selectedForMerge.mapNotNull { entries.getOrNull(it) }
            val hasMixedTypes = mergeObjs.map { it.optString("type") }.distinct().size > 1
            val mergedTotal = mergeObjs.sumOf { it.optDouble("amount", 0.0) }
            val firstCrop = mergeObjs.firstOrNull()?.optString("crop") ?: (crops.firstOrNull()?.getString("id") ?: "orange")
            val firstTs = mergeObjs.maxOfOrNull { it.optLong("ts", System.currentTimeMillis()) } ?: System.currentTimeMillis()

            AlertDialog(
                onDismissRequest = { showMergeDialog = false },
                title = { Text(tr("دمج ${digits(mergeObjs.size.toString(), ar)} عمليات", "Merge ${mergeObjs.size} Entries")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasMixedTypes) {
                            Text(
                                tr("\u26a0\ufe0f خلي بالك: إنت محدد مصروفات ومبيعات مع بعض. اختر النوع اللي يتسجل بيه المجموع، أو الغي التحديد.",
                                    "\u26a0\ufe0f Mixed expenses and sales selected. Choose type for merged entry."),
                                color = Color(0xFFC93B3B),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(mergeType == "expense", { mergeType = "expense" }, { Text(tr("مصروف", "Expense")) })
                            FilterChip(mergeType == "income", { mergeType = "income" }, { Text(tr("بيع / إنتاج", "Sale")) })
                        }
                        OutlinedTextField(
                            value = mergeName,
                            onValueChange = { mergeName = it },
                            label = { Text(tr("الاسم الموحد بعد الدمج", "Merged item name")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            tr("الإجمالي المجمّع: ", "Combined Total: ") + fmt(mergedTotal, ar, 0) + tr(" ج.م", " EGP"),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = mergeName.isNotBlank() && mergedTotal > 0,
                        onClick = {
                            val toRemove = selectedForMerge.toSet()
                            val arr = loadLedger()
                            val newArr = JSONArray()
                            for (i in 0 until arr.length()) {
                                if (i !in toRemove) newArr.put(arr.getJSONObject(i))
                            }
                            newArr.put(JSONObject()
                                .put("type", mergeType)
                                .put("crop", firstCrop)
                                .put("title", mergeName.trim())
                                .put("amount", mergedTotal)
                                .put("ts", firstTs))
                            saveLedger(newArr)
                            entries = newArr.objects()
                            selectedForMerge.clear()
                            mergeMode = false
                            showMergeDialog = false
                            onChanged()
                        }
                    ) { Text(tr("تأكيد الدمج", "Merge")) }
                },
                dismissButton = { TextButton({ showMergeDialog = false }) { Text(tr("إلغاء", "Cancel")) } }
            )
        }

        if (showCloseYear) {
            val yearLabel = if (selectedYear == 0) tr("كل السنوات", "All years") else selectedYear.toString()
            val monthLabel = if (selectedMonth == 0) "" else tr(" — شهر $selectedMonth", " — Month $selectedMonth")
            AlertDialog(
                onDismissRequest = { showCloseYear = false },
                title = { Text(tr("تقفيل حساب $yearLabel$monthLabel", "Summary ($yearLabel$monthLabel)")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("عدد العمليات المسجلة: ", "Entries count: ") + digits(filtered.size.toString(), ar))
                        Text(tr("إجمالي المصروفات: ", "Total Expenses: ") + fmt(totalExp, ar, 0) + tr(" ج.م", " EGP"))
                        Text(tr("إجمالي المبيعات: ", "Total Sales: ") + fmt(totalRev, ar, 0) + tr(" ج.م", " EGP"))
                        Text(
                            tr("صافي الربح: ", "Net Profit: ") + fmt(profit, ar, 0) + tr(" ج.م", " EGP"),
                            fontWeight = FontWeight.Bold,
                            color = if (profit >= 0) Color(0xFF1B5E3F) else Color(0xFFC93B3B)
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val summary = tr(
                            "تقفيل حسابات المزرعة ($yearLabel$monthLabel)\nالمصروفات: ${fmt(totalExp, ar, 0)} ج.م\nالمبيعات: ${fmt(totalRev, ar, 0)} ج.م\nصافي الربح: ${fmt(profit, ar, 0)} ج.م",
                            "Farm Summary ($yearLabel$monthLabel)\nExpenses: ${fmt(totalExp, ar, 0)} EGP\nSales: ${fmt(totalRev, ar, 0)} EGP\nNet Profit: ${fmt(profit, ar, 0)} EGP"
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(tr("\uD83D\uDCB0 دفتر المصروفات والإنتاج", "\uD83D\uDCB0 Farm Ledger & Profit"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selectedYear == 0, { selectedYear = 0; selectedForMerge.clear() }, { Text(tr("كل السنوات", "All years")) })
                    years.forEach { y ->
                        FilterChip(selectedYear == y, { selectedYear = y; selectedForMerge.clear() }, { Text(digits(y.toString(), ar)) })
                    }
                }

                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selectedMonth == 0, { selectedMonth = 0; selectedForMerge.clear() }, { Text(tr("كل الشهور", "All months")) })
                    for (m in 1..12) {
                        FilterChip(selectedMonth == m, { selectedMonth = m; selectedForMerge.clear() }, { Text(tr("شهر ${digits(m.toString(), ar)}", "M$m")) })
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("إجمالي المصروفات: ", "Total Expenses: ") + fmt(totalExp, ar, 0) + tr(" ج.م", " EGP"))
                        Text(tr("إجمالي المبيعات: ", "Total Sales: ") + fmt(totalRev, ar, 0) + tr(" ج.م", " EGP"))
                        Text(
                            tr("صافي الربح: ", "Net Profit: ") + fmt(profit, ar, 0) + tr(" ج.م", " EGP"),
                            fontWeight = FontWeight.Bold,
                            color = if (profit >= 0) Color(0xFF1B5E3F) else Color(0xFFC93B3B)
                        )
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showCloseYear = true }, modifier = Modifier.weight(1f)) {
                        Text(tr("\uD83D\uDCCA تقفيل / تقرير", "\uD83D\uDCCA Close / Report"), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            mergeMode = !mergeMode
                            if (!mergeMode) selectedForMerge.clear()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (mergeMode) tr("إلغاء الدمج", "Cancel Merge") else tr("\uD83D\uDD17 تحديد للدمج", "\uD83D\uDD17 Select to Merge"), maxLines = 1)
                    }
                }

                if (mergeMode && selectedForMerge.size >= 2) {
                    Button(
                        onClick = {
                            val first = entries.getOrNull(selectedForMerge.first())
                            mergeName = first?.optString("title") ?: ""
                            mergeType = first?.optString("type") ?: "expense"
                            showMergeDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(tr("دمج المحدد (${digits(selectedForMerge.size.toString(), ar)} عمليات)", "Merge Selected (${selectedForMerge.size})"))
                    }
                }

                if (!mergeMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(isExpense, { isExpense = true }, { Text(tr("مصروف", "Expense")) })
                        FilterChip(!isExpense, { isExpense = false }, { Text(tr("بيع / إنتاج", "Sale / Income")) })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        crops.forEach { c ->
                            val cid = c.getString("id")
                            FilterChip(selectedCrop == cid, { selectedCrop = cid }, { Text(c.getString("icon") + " " + c.getString(lang())) })
                        }
                    }
                    OutlinedTextField(title, { title = it }, label = { Text(tr("البيان (مثال: رشة نحاس / راتب عمال / بيع)", "Note (e.g. Copper spray / Labor / Sale)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(
                        amount, { amount = it },
                        label = { Text(tr("المبلغ (ج.م)", "Amount (EGP)")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                    Button(
                        enabled = amount.num() > 0,
                        onClick = {
                            val arr = loadLedger()
                            arr.put(JSONObject()
                                .put("type", if (isExpense) "expense" else "income")
                                .put("crop", selectedCrop)
                                .put("title", title.ifBlank { if (isExpense) tr("مصروف عام", "Expense") else tr("مبيعات", "Sale") })
                                .put("amount", amount.num())
                                .put("ts", System.currentTimeMillis()))
                            saveLedger(arr)
                            entries = arr.objects()
                            title = ""; amount = ""
                            onChanged()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("إضافة للسجل", "Add Entry")) }
                }

                HorizontalDivider()
                Text(tr("عرض العمليات (${digits(filtered.size.toString(), ar)})", "Entries (${filtered.size})"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (filtered.isEmpty()) {
                    Text(tr("مفيش عمليات مسجلة في الفترة دي.", "No entries recorded in this period."), style = MaterialTheme.typography.bodySmall)
                }
                filtered.reversed().forEach { (origIdx, e) ->
                    val sign = if (e.optString("type") == "expense") "-" else "+"
                    val color = if (e.optString("type") == "expense") Color(0xFFC93B3B) else Color(0xFF1B5E3F)
                    val cropIcon = crops.firstOrNull { it.getString("id") == e.optString("crop") }?.optString("icon") ?: ""
                    val dateStr = formatEntryDate(e.optLong("ts", 0L))
                    val checked = origIdx in selectedForMerge
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = mergeMode) {
                                if (checked) selectedForMerge.remove(origIdx) else selectedForMerge.add(origIdx)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (mergeMode) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    if (on) { if (!checked) selectedForMerge.add(origIdx) } else selectedForMerge.remove(origIdx)
                                }
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text("$cropIcon ${e.optString("title")}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            if (dateStr.isNotEmpty()) Text(dateStr, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                        Text("$sign${fmt(e.optDouble("amount"), ar, 0)}" + tr(" ج", " EGP"), color = color, fontWeight = FontWeight.Bold)
                        if (!mergeMode) {
                            IconButton(onClick = {
                                editingIndex = origIdx
                                editTitle = e.optString("title")
                                editAmount = e.optDouble("amount", 0.0).let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }
                                editIsExpense = e.optString("type") == "expense"
                                editCrop = e.optString("crop", crops.firstOrNull()?.getString("id") ?: "orange")
                            }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = tr("تعديل", "Edit"), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = {
                                val arr = loadLedger()
                                val newArr = JSONArray()
                                for (i in 0 until arr.length()) if (i != origIdx) newArr.put(arr.getJSONObject(i))
                                saveLedger(newArr)
                                entries = newArr.objects()
                                onChanged()
                            }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = tr("حذف", "Delete"), tint = Color(0xFFC93B3B), modifier = Modifier.size(18.dp))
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
                    Text(tr("انسخ النص ده واحفظه عندك، أو الصق نسخة قديمة واضغط «استرجاع». (ملف عقل التطبيق له نسخ واسترجاع خاص على Google Drive من إعدادات الترس ← عقل التطبيق).", "Copy this JSON to save your data, or paste an old backup and tap Restore."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = { jsonText = it },
                        modifier = Modifier.fillMaxWidth().height(170.dp),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    if (status.isNotEmpty()) Text(status, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ok = importPrefsJson(jsonText)
                    status = if (ok) tr("\u2705 تم الاسترجاع بنجاح", "\u2705 Restored successfully")
                    else tr("\u26a0\ufe0f النص غير صالح", "\u26a0\ufe0f Invalid JSON")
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
    fun Block(c: JSONObject, open: () -> Unit) {
        val id = c.getString("id")
        val month = today.get(Calendar.MONTH) + 1
        val year = today.get(Calendar.YEAR)
        val owned = prefs().getStringSet("var_$id", emptySet()) ?: emptySet()
        val all = c.getJSONArray("plan").objects() + c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
        val due = all.filter { it.getInt("month") == month }
        val done = due.count { prefs().getBoolean("done_${year}_${id}_${month}_${it.getString("en")}", false) }
        val progress = if (due.isEmpty()) 1f else done.toFloat() / due.size.toFloat()

        val colors = when (id) {
            "orange" -> listOf(Color(0xFF7C2D12), Color(0xFFD97706))
            "mandarin" -> listOf(Color(0xFF7C2D12), Color(0xFF15803D))
            "mango" -> listOf(Color(0xFF14532D), Color(0xFFA16207))
            else -> listOf(Color(0xFF064E3B), Color(0xFF16A34A))
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(colors))
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(24.dp))
                .clickable(onClick = open)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.getString(lang()), color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val badge = if (due.isEmpty()) tr("مفيش مهام الشهر ده", "No tasks this month")
                    else tr("مكتمل $done من ${due.size} للشهر", "$done / ${due.size} done this month")
                    Text(badge, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                }
                Text(c.getString("icon"), style = MaterialTheme.typography.displayMedium)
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
    fun Detail(c: JSONObject, onBrainUpdated: () -> Unit) {
        val ctx = this@MainActivity
        val scope = rememberCoroutineScope()
        val id = c.getString("id")
        val cAr = c.getString("ar")
        val cEn = c.getString("en")
        val month = today.get(Calendar.MONTH) + 1
        var full by rememberSaveable { mutableStateOf(false) }
        var low by remember { mutableStateOf(prefs().getBoolean("low_$id", false)) }
        var young by remember { mutableStateOf(prefs().getBoolean("young_$id", false)) }
        val owned = remember { mutableStateListOf<String>().apply { addAll(prefs().getStringSet("var_$id", emptySet())!!) } }

        val alerts = remember(id) { AgroBrain.alertsForCrop(ctx, id, cAr, cEn) }
        var newSymptom by remember { mutableStateOf("") }
        var adviceBusy by remember { mutableStateOf(false) }
        var adviceErr by remember { mutableStateOf("") }
        var savedAdvice by remember(id) { mutableStateOf(AgroBrain.getCropAdvice(ctx, id)) }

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

        alerts.take(2).forEach { a ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFD97706).copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("\u26a0\ufe0f " + tr("تنبيه وقائي منتشر الفترة دي: ${a.title}", "Preventive Alert: ${a.title}"), fontWeight = FontWeight.Bold, color = Color(0xFFD97706), style = MaterialTheme.typography.bodySmall)
                    if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.labelSmall)
                    Text(tr("الوقاية المقترحة: ${a.prevention}", "Prevention: ${a.prevention}"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("\u2728 تحديث ذكي لأنسب رشة (نص قصير)", "\u2728 Smart Spray Suggestion (Low Tokens)"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = newSymptom,
                    onValueChange = { newSymptom = it },
                    label = { Text(tr("لاحظت عرض/مرض جديد بعد آخر رشة؟ (اختياري)", "New symptom noticed? (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !adviceBusy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        adviceBusy = true; adviceErr = ""
                        val temp = prefs().getString("w_temp", "") ?: ""
                        val wind = prefs().getString("w_wind", "") ?: ""
                        val alertTitles = alerts.take(3).joinToString("، ") { it.title }
                        val recentLearned = AgroBrain.searchLocal(ctx, "$cAr $newSymptom", 2)
                            .joinToString("؛ ") { "${it.disease}: ${it.treatment.take(70)}" }
                        val prompt = "أنت خبير زراعي مصري. المحصول: $cAr. الشهر: $month. الجو الآن: حرارة ${temp}°C ورياح ${wind} كم/س. " +
                            (if (newSymptom.isNotBlank()) "عرض جديد لاحظته: $newSymptom. " else "") +
                            (if (alertTitles.isNotBlank()) "تنبيهات شائعة: $alertTitles. " else "") +
                            (if (recentLearned.isNotBlank()) "خبرة سابقة: $recentLearned. " else "") +
                            "اقترح بإيجاز (3–4 سطور): أنسب رشة وقائية/علاجية الآن، أنسب توقيت في اليوم، وأهم تحذير."
                        scope.launch {
                            val res = AiRouter.askText(ctx, prompt)
                            adviceBusy = false
                            if (res.ok) {
                                AgroBrain.saveCropAdvice(ctx, id, res.text)
                                if (newSymptom.isNotBlank()) {
                                    AgroBrain.addEntry(
                                        ctx,
                                        BrainEntry(
                                            id = UUID.randomUUID().toString(),
                                            crop = cAr,
                                            disease = newSymptom.trim(),
                                            symptoms = newSymptom.trim(),
                                            treatment = res.text.take(300),
                                            activeIngredient = "",
                                            source = "ai",
                                            provider = res.providerUsed,
                                            ts = System.currentTimeMillis()
                                        )
                                    )
                                }
                                savedAdvice = AgroBrain.getCropAdvice(ctx, id)
                                AgroBrain.tryAutoSyncDrive(ctx)
                                onBrainUpdated()
                            } else {
                                adviceErr = res.error
                            }
                        }
                    }
                ) {
                    Text(if (adviceBusy) tr("جارٍ التحديث...", "Updating...") else tr("تحديث ذكي حسب الجو والشهر", "Smart Refresh Now"))
                }
                if (adviceErr.isNotBlank()) {
                    Text(adviceErr, color = Color(0xFFC93B3B), style = MaterialTheme.typography.labelSmall)
                }
                savedAdvice?.let { (txt, ts) ->
                    Text(tr("آخر توصية (${AgroBrain.formatTime(ts)}):", "Last advice:"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(txt, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        FarmCard(farm, c.getString(lang()), lang() == "ar") {
            farm = it
            save("area_f_$id", it.feddan)
            save("area_k_$id", it.kirat)
            save("trees_$id", it.trees)
            save("tank_l_$id", it.tank)
            save("water_l_$id", it.water)
        }

        val varieties = c.getJSONArray("varieties")
        for (i in 0 until varieties.length()) {
            val (ar, en) = varieties.getString(i).split("|")
            Row {
                Checkbox(en in owned, {
                    if (it) owned.add(en) else owned.remove(en)
                    prefs().edit().putStringSet("var_$id", owned.toSet()).apply()
                })
                Text(tr(ar, en), Modifier.padding(top = 12.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(low, { low = !low; prefs().edit().putBoolean("low_$id", low).apply() }, { Text(tr("ميزانية قليلة", "Low budget")) })
            FilterChip(young, { young = !young; prefs().edit().putBoolean("young_$id", young).apply() }, { Text(stringResource(R.string.young)) })
        }

        val all = c.getJSONArray("plan").objects() +
            c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
        val list = all.filter {
            it.getInt("month") == month && !(young && it.getBoolean("matureOnly")) &&
                !(low && it.getString("priority") != "essential")
        }
        Track(c.getString("icon"), month)
        if (list.isEmpty()) Text(tr("لا يوجد رش مطلوب", "No spray needed"))
        list.forEach { key(id, it.getString("en")) { SprayCard(id, c.getString("icon"), it, farm, lang() == "ar", low) } }
        OutlinedButton({ full = !full }) { Text(tr("الخطة كاملة", "Full Plan") + if (full) " \u25b2" else " \u25bc") }
        if (full) for (m in 1..12) {
            val items = all.filter {
                it.getInt("month") == m && !(young && it.getBoolean("matureOnly")) &&
                    !(low && it.getString("priority") != "essential")
            }
            val faded = Modifier.alpha(if (m < month) 0.45f else 1f)
            Text(tr("شهر $m", "Month $m") + if (m > month) " \uD83D\uDD12" else "", faded, style = MaterialTheme.typography.titleSmall)
            if (items.isEmpty()) Text(tr("لا يوجد رش", "No spray needed"), faded)
            items.forEach {
                val isDone = prefs().getBoolean("done_${today.get(Calendar.YEAR)}_${id}_${m}_${it.getString("en")}", false)
                val mark = if (isDone) "\u2705" else if (m < month) tr("(لم يُسجّل)", "(not recorded)") else if (m == month) "\u23f3" else ""
                Text("${it.getString(lang())} $mark", faded)
            }
        }
        Text(
            tr(
                "إرشادات عامة غير معتمدة: اتبع ملصق العبوة وفترة الأمان، وراجع مهندسًا زراعيًا.",
                "General unverified guidance: follow the product label and pre-harvest interval, and ask an agronomist."
            ),
            color = Color(0xFFC93B3B)
        )
    }

    @Composable
    fun Track(icon: String, month: Int) {
        val day = today.get(Calendar.DAY_OF_MONTH)
        val days = today.getActualMaximum(Calendar.DAY_OF_MONTH)
        val f = (day.toFloat() / days).coerceIn(0.01f, 0.99f)
        Text(
            tr("الشهر $month \u2014 يوم $day من $days", "Month $month, day $day of $days"),
            style = MaterialTheme.typography.titleLarge
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(f).height(10.dp).background(Color(0xFF3DA35D), RoundedCornerShape(5.dp)))
            Text(icon, style = MaterialTheme.typography.headlineSmall)
            Box(Modifier.weight(1f - f).height(6.dp).background(Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(3.dp)))
        }
    }
}
