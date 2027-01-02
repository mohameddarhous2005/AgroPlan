package com.agroplan
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Per-crop inputs stored separately for each crop block. */
data class Farm(
    val feddan: String,
    val kirat: String,
    val trees: String,
    val tank: String,
    val water: String
) {
    val area get() = (feddan.num() + kirat.num() / 24.0).coerceAtLeast(0.0)
}

@Composable
fun NumField(value: String, label: String, modifier: Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )

@Composable
fun FarmCard(farm: Farm, cropName: String, ar: Boolean, onChange: (Farm) -> Unit) {
    fun tr(a: String, e: String) = if (ar) a else e
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("بيانات أرض $cropName", "$cropName plot settings"), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(farm.feddan, tr("فدان", "Feddan"), Modifier.weight(1f)) { onChange(farm.copy(feddan = it)) }
                NumField(farm.kirat, tr("قيراط", "Qirat"), Modifier.weight(1f)) { onChange(farm.copy(kirat = it)) }
                NumField(farm.trees, tr("عدد الشجر", "Trees"), Modifier.weight(1f)) { onChange(farm.copy(trees = it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(farm.tank, tr("خزان الموتور (لتر)", "Motor tank (L)"), Modifier.weight(1f)) { onChange(farm.copy(tank = it)) }
                NumField(farm.water, tr("ماء الفدان (لتر)", "Water L/feddan"), Modifier.weight(1f)) { onChange(farm.copy(water = it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("100", "200", "300", "600").forEach {
                    FilterChip(
                        selected = farm.tank.num() == it.toDouble(),
                        onClick = { onChange(farm.copy(tank = it)) },
                        label = { Text(digits(it, ar) + tr(" لتر", " L")) }
                    )
                }
            }
        }
    }
}

private fun friendlyWhy(t: JSONObject, ar: Boolean): String {
    val raw = t.getString(if (ar) "whyAr" else "whyEn")
    val risk = t.optString("risk", "pest")
    if (!ar) return "In simple words: $raw. Spraying on time protects your trees and keeps the fruit clean and healthy."
    return when (risk) {
        "blossom" -> "بص يا سيدي، باختصار كده: \"$raw\". الرشة دي بتثبت الزهر على الشجرة عشان ما يقعش على الأرض وتطلعلك طرح حلو وكبير."
        "rot" -> "خد بالك من الحتة دي: \"$raw\". ده مرض فطري بيخلي الثمرة تعفن أو تنشف وتضيع عليك. لو رشنا في ميعادها بنحمي الشجرة والفروع."
        "size" -> "بكل بساطة: \"$raw\". دي رشة بتساعد الثمرة تكبر وتملى عصير وتدي وزن حلو."
        else -> "يا صاحبي القصة كلها إن: \"$raw\". في حشرات أو آفات بتبوظ الورق أو تاكل الثمرة، لما نرش في الوقت الصح بنوقفها بدري."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SprayCard(crop: String, icon: String, t: JSONObject, farm: Farm, ar: Boolean, low: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val visualProfile = LocalUiSettings.current.visualProfile()
    val ai = t.getString("activeIngredient")
    val labelCalculator = t.optBoolean("labelCalculator", false)
    val treatmentTask = ai.isNotBlank() || labelCalculator
    val name = t.getString(if (ar) "ar" else "en")
    val uid = "${crop}_${t.getInt("month")}_${t.getString("en")}"
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val key = "done_${year}_$uid"
    val skipKey = "skip_${year}_$uid"
    val phiStartKey = "phi_start_${year}_$uid"
    val phiDaysKey = "phi_days_$uid"
    val altNameKey = "alt_name_${year}_$uid"
    val altPriceKey = "alt_price_${year}_$uid"
    val extraDiseaseKey = "extra_disease_${year}_$uid"
    val extraTreatKey = "extra_treat_${year}_$uid"
    val outcomeKey = "spray_outcome_$uid"

    var done by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
    var skipped by remember(skipKey) { mutableStateOf(prefs.getBoolean(skipKey, false)) }
    var phiStart by remember(phiStartKey) { mutableStateOf(prefs.getLong(phiStartKey, 0L)) }
    var phiDaysText by remember(phiDaysKey) { mutableStateOf(prefs.getString(phiDaysKey, "") ?: "") }
    var showWhy by remember { mutableStateOf(false) }
    var showHowTo by remember { mutableStateOf(false) }

    var altName by remember(altNameKey) { mutableStateOf(prefs.getString(altNameKey, "") ?: "") }
    var altPrice by remember(altPriceKey) { mutableStateOf(prefs.getString(altPriceKey, "") ?: "") }

    var followPhoto by remember(key) { mutableStateOf<Bitmap?>(null) }
    var followCameraError by remember(key) { mutableStateOf("") }
    var followCaptureUriString by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var followCaptureFilePath by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var extraDisease by remember(extraDiseaseKey) { mutableStateOf(prefs.getString(extraDiseaseKey, "") ?: "") }
    var extraTreat by remember(extraTreatKey) { mutableStateOf(prefs.getString(extraTreatKey, "") ?: "") }
    var showFollowBox by remember { mutableStateOf(false) }
    var sprayOutcome by remember(outcomeKey) { mutableStateOf(prefs.getString(outcomeKey, "") ?: "") }

    val followCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = followCaptureUriString?.let { Uri.parse(it) }
        followCaptureUriString = null
        if (saved && uri != null) {
            val decoded = decodeSampledBitmap(ctx, uri)
            if (decoded.bitmap != null) {
                followPhoto = decoded.bitmap
                followCameraError = ""
            } else {
                followCameraError = decoded.error
            }
        } else {
            followCaptureFilePath?.let { File(it).delete() }
            followCameraError = tr("لم تُحفظ الصورة من الكاميرا؛ أعد المحاولة أو اختر صورة أخرى.", "The camera did not save the photo; retry or choose another image.")
        }
        followCaptureFilePath = null
    }
    fun captureFollowPhoto() {
        try {
            val dir = File(ctx.filesDir, "followup_captures")
            if (!dir.exists() && !dir.mkdirs()) throw IOException("تعذر إنشاء مجلد الصور الداخلي")
            val file = File(dir, "follow_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            followCaptureFilePath = file.absolutePath
            followCaptureUriString = uri.toString()
            followCamera.launch(uri)
        } catch (e: Exception) {
            followCaptureFilePath?.let { File(it).delete() }
            followCaptureFilePath = null
            followCaptureUriString = null
            followCameraError = tr(
                "تعذر فتح الكاميرا: ${e.localizedMessage ?: e.javaClass.simpleName}.",
                "Could not open the camera: ${e.localizedMessage ?: e.javaClass.simpleName}."
            )
        }
    }
    val followCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) captureFollowPhoto()
        else followCameraError = tr(
            "إذن الكاميرا مرفوض. اسمح به من إعدادات الهاتف أو استخدم صورة أخرى.",
            "Camera permission was denied. Allow it in phone settings or use another photo."
        )
    }
    fun requestFollowPhoto() {
        followCameraError = ""
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            captureFollowPhoto()
        } else {
            followCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    val followStatus = prefs.getString("follow_status_$uid", null)
    val tool = t.optString(if (ar) "toolAr" else "toolEn", if (ar) "موتور رش" else "Motor sprayer")
    val target = t.optString(if (ar) "targetAr" else "targetEn", if (ar) "الشجرة والأوراق" else "Tree and leaves")

    if (showWhy) {
        ModalBottomSheet(onDismissRequest = { showWhy = false }) {
            Column(Modifier.padding(20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("يعني إيه الكلام ده ببساطة؟ \uD83C\uDF3F", "What does this mean simply? \uD83C\uDF3F"),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                RiskArt(t.optString("risk", "pest"), crop, done)
                Text(
                    if (labelCalculator) {
                        tr(
                            "تابع الآفة أو الخدمة المسجلة، ولا تستخدم مبيداً قبل مراجعة ملصق المنتج ومهندس زراعي محلي.",
                            "Scout for the listed pest or task; do not apply a pesticide without checking its label and a local agronomist."
                        )
                    } else friendlyWhy(t, ar),
                    style = MaterialTheme.typography.bodyLarge
                )
                val expected = t.getString(if (ar) "expectedAr" else "expectedEn")
                if (expected.isNotEmpty()) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))) {
                        Text(tr("النتيجة لما ترش في ميعادها: ", "When you spray on time: ") + expected,
                            Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(onClick = { showWhy = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("تمام، فهمت", "Got it"))
                }
            }
        }
    }

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (followStatus != null) {
                val badge = if (followStatus == "done")
                    tr("\u2705 تم تأكيد المتابعة من الإشعار", "\u2705 Follow-up marked done")
                else
                    tr("\u23ed\ufe0f تم تخطي المتابعة", "\u23ed\ufe0f Follow-up skipped")
                Text(badge, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            if (skipped && !done) {
                Text(
                    tr("\u23ed\ufe0f تم تخطي رشة الشهر ده", "\u23ed\ufe0f Skipped for this month"),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFD97706),
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (ai.isNotEmpty()) {
                val treeNote = if (farm.trees.num() > 0) tr(" | الشجر: ", " | Trees: ") + fmt(farm.trees.num(), ar, 0) else ""
                Text(
                    tr("الحساب على: ", "Calculated for: ") + fmt(farm.area, ar, 2) +
                        tr(" فدان", " feddan") + treeNote +
                        tr(" | خزان: ", " | Tank: ") + fmt(farm.tank.num(), ar, 0) + tr(" لتر", " L"),
                    style = MaterialTheme.typography.labelLarge
                )
                RiskArt(t.optString("risk", "pest"), crop, done)

                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(tr("الأداة: ", "Tool: ") + tool, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Text(tr("بنرش إيه: ", "Target: ") + target, style = MaterialTheme.typography.bodySmall)
                    }
                }

                val arrowScale by if (visualProfile.animationsEnabled) {
                    animateFloatAsState(
                        targetValue = if (showHowTo) 1.2f else 1f,
                        animationSpec = tween(visualProfile.durationMillis(350).coerceAtLeast(1)),
                        label = "fruitBounce"
                    )
                } else rememberUpdatedState(if (showHowTo) 1.2f else 1f)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().clickable { showHowTo = !showHowTo }
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AgroGlyph(
                                agroGlyphTypeFromLegacy(icon),
                                modifier = Modifier.scale(arrowScale),
                                iconSize = 28.dp
                            )
                            Text(tr("طريقة التحضير والرش (خطوة بخطوة)", "How to mix & spray (step-by-step)"), fontWeight = FontWeight.Bold)
                        }
                        Icon(if (showHowTo) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
                    }
                }
                AnimatedVisibility(
                    visible = showHowTo,
                    enter = if (visualProfile.animationsEnabled) {
                        expandVertically(tween(visualProfile.durationMillis(300).coerceAtLeast(1))) +
                            fadeIn(tween(visualProfile.durationMillis(300).coerceAtLeast(1)))
                    } else androidx.compose.animation.EnterTransition.None,
                    exit = if (visualProfile.animationsEnabled) {
                        shrinkVertically(tween(visualProfile.durationMillis(220).coerceAtLeast(1))) +
                            fadeOut(tween(visualProfile.durationMillis(220).coerceAtLeast(1)))
                    } else androidx.compose.animation.ExitTransition.None
                ) {
                    PrepGuideBox(tool, target, ar)
                }
            }

            Row(
                Modifier.fillMaxWidth().clickable { showWhy = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    tr("السبب: ", "Why: ") + t.getString(if (ar) "whyAr" else "whyEn"),
                    modifier = Modifier.weight(1f),
                    textDecoration = TextDecoration.Underline,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
            Text(tr("اضغط على السبب عشان تفهمه بالعامية ببساطة", "Tap the reason for a simple explanation"),
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)

            val expected = t.getString(if (ar) "expectedAr" else "expectedEn")
            if (expected.isNotEmpty()) Text(tr("النتيجة المتوقعة: ", "Expected result: ") + expected)
            if (treatmentTask) {
                if (ai.isNotBlank()) {
                    Text(
                        tr(
                            if (t.optBoolean("treatmentUnverified", false)) "المادة المذكورة في الخطة (غير مراجعة): " else "المادة الفعالة: ",
                            if (t.optBoolean("treatmentUnverified", false)) "Historical plan ingredient (unverified): " else "Active ingredient: "
                        ) + ai,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        tr(
                            "لا توجد مادة أو جرعة مراجَعة لهذا البند. أدخل بيانات المنتج والجرعة من الملصق فقط.",
                            "No reviewed product or rate is available. Enter product and dosage details from its label only."
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (t.getString("irrigation") == "after")
                    Text("\uD83D\uDCA7 " + tr("رش بعد الري والأرض رطبة", "Spray after irrigation, on moist soil"))
                if (crop == "mandarin") Text(stringResource(R.string.unsafe), color = Color(0xFFC93B3B))
                if (labelCalculator && ai.isBlank()) {
                    val labelProduct = remember(uid) {
                        JSONObject()
                            .put("unit", "ml")
                            .put("placeholder", true)
                    }
                    ProductBox("${uid}_label", name, "", labelProduct, farm, ar)
                } else {
                    Products(uid, name, ai, t, farm, ar, low)
                }

                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr("جبت دواء بديل مش من القائمة؟ (اختياري)", "Bought a different product? (optional)"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = altName,
                                onValueChange = {
                                    altName = it
                                    prefs.edit().putString(altNameKey, it).apply()
                                },
                                label = { Text(tr("اسم الدواء البديل", "Alt. name")) },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f)
                            )
                            NumField(
                                value = altPrice,
                                label = tr("السعر (ج)", "Price"),
                                modifier = Modifier.weight(1f)
                            ) {
                                altPrice = it
                                prefs.edit().putString(altPriceKey, it).apply()
                            }
                        }
                    }
                }
            }

            if (done && altName.isNotBlank()) {
                val pText = if (altPrice.isNotBlank()) " — ${digits(altPrice, ar)}" + tr(" ج.م", " EGP") else ""
                Text(
                    tr("\uD83D\uDCE6 الدواء المستخدم: $altName$pText", "\uD83D\uDCE6 Used product: $altName$pText"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (done && treatmentTask && phiStart > 0L) {
                val phiDays = phiDaysText.num().toLong().coerceAtLeast(0L)
                val elapsed = TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - phiStart).coerceAtLeast(0L))
                val remaining = (phiDays - elapsed).coerceAtLeast(0L)
                val hasLabelPhi = phiDaysText.isNotBlank() && phiDays > 0L
                val safe = hasLabelPhi && remaining == 0L
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (safe) Color(0xFF1B5E3F).copy(alpha = 0.12f) else Color(0xFFC93B3B).copy(alpha = 0.12f)
                    )
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when {
                                !hasLabelPhi -> tr(
                                    "\u26a0 أدخل فترة الأمان كما هي على ملصق المنتج قبل تحديد موعد الجمع.",
                                    "\u26a0 Enter the product-label PHI before deciding when to harvest."
                                )
                                safe -> tr("\u2705 اكتملت فترة الأمان المسجلة على الملصق", "\u2705 Product-label PHI elapsed")
                                else -> tr(
                                    "\u23f3 فترة الأمان (PHI): فاضل ${digits(remaining.toString(), ar)} يوم قبل الجمع",
                                    "\u23f3 Pre-harvest interval: $remaining day(s) left"
                                )
                            },
                            fontWeight = FontWeight.Bold,
                            color = if (safe) Color(0xFF1B5E3F) else Color(0xFFC93B3B)
                        )
                        AgroGlossaryInfo(AgroGlossary.PHI)
                        NumField(
                            value = phiDaysText,
                            label = tr("أيام الأمان من ملصق العبوة", "PHI days from product label"),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            phiDaysText = it
                            prefs.edit().putString(phiDaysKey, it).apply()
                        }
                    }
                }
            }

            if (done) {
                Text(
                    tr("نتيجة المتابعة بعد الرش (اختيارية)", "Optional post-spray outcome"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "improved" to tr("تحسّن", "Improved"),
                        "unchanged" to tr("مفيش تغيير", "Unchanged"),
                        "worse" to tr("الأعراض زادت", "Worse")
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = sprayOutcome == value,
                            onClick = {
                                sprayOutcome = value
                                prefs.edit().putString(outcomeKey, value).apply()
                                val temp = prefs.getString("w_temp", "").orEmpty()
                                val wind = prefs.getString("w_wind", "").orEmpty()
                                val weather = buildList {
                                    if (temp.isNotBlank()) add("$temp°C")
                                    if (wind.isNotBlank()) add("$wind كم/س")
                                }.joinToString("، ")
                                val verified = t.optString("verificationStatus") == KnowledgeVerification.OFFICIAL_VERIFIED.name
                                FarmLearningStore.record(
                                    context = ctx,
                                    cropId = crop,
                                    topic = name,
                                    outcome = value,
                                    weather = weather,
                                    verifiedTreatment = ai,
                                    sourceStatus = if (verified) KnowledgeVerification.OFFICIAL_VERIFIED
                                    else KnowledgeVerification.PENDING_REVIEW
                                )
                            },
                            label = { Text(label, maxLines = 1) }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showFollowBox = !showFollowBox },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        tr("\uD83D\uDCF8 متابعة المحصول بالصور / مرض جديد", "\uD83D\uDCF8 Photo Follow-up / New Issue") +
                            if (showFollowBox) " \u25b2" else " \u25bc"
                    )
                }
                if (extraDisease.isNotBlank() || extraTreat.isNotBlank()) {
                    Text(
                        tr("\u26a0\ufe0f ملاحظة مضافة للخطة: ", "\u26a0\ufe0f Added note: ") +
                            listOf(extraDisease, extraTreat).filter { it.isNotBlank() }.joinToString(" \u2192 "),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFD97706)
                    )
                }
                AnimatedVisibility(
                    visible = showFollowBox,
                    enter = if (visualProfile.animationsEnabled) {
                        expandVertically(tween(visualProfile.durationMillis(280).coerceAtLeast(1))) +
                            fadeIn(tween(visualProfile.durationMillis(280).coerceAtLeast(1)))
                    } else androidx.compose.animation.EnterTransition.None,
                    exit = if (visualProfile.animationsEnabled) {
                        shrinkVertically(tween(visualProfile.durationMillis(200).coerceAtLeast(1))) +
                            fadeOut(tween(visualProfile.durationMillis(200).coerceAtLeast(1)))
                    } else androidx.compose.animation.ExitTransition.None
                ) {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier.fillMaxWidth().height(110.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .clickable { requestFollowPhoto() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (followPhoto != null) {
                                    Image(followPhoto!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Text(tr("\uD83D\uDCF8 اضغط لتصوير المحصول بعد الرش", "\uD83D\uDCF8 Tap to capture post-spray photo"),
                                        style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (followCameraError.isNotBlank()) {
                                Text(followCameraError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedTextField(
                                value = extraDisease,
                                onValueChange = {
                                    extraDisease = it
                                    prefs.edit().putString(extraDiseaseKey, it).apply()
                                },
                                label = { Text(tr("ظهر مرض تاني؟ (مثال: بياض / عنكبوت)", "New disease seen? (optional)")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = extraTreat,
                                onValueChange = {
                                    extraTreat = it
                                    prefs.edit().putString(extraTreatKey, it).apply()
                                },
                                label = { Text(tr("العلاج المضاف للخطة (مثال: كبريت / أبامكتين)", "Added treatment (optional)")) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !done,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        done = true
                        skipped = false
                        val now = System.currentTimeMillis()
                        phiStart = now
                        prefs.edit()
                            .putBoolean(key, true)
                            .putBoolean(skipKey, false)
                            .putLong(phiStartKey, now)
                            .apply()
                        if (ai.isNotEmpty()) {
                            scheduleFollowUp(
                                ctx,
                                JSONObject(t.toString())
                                    .put("id", uid)
                                    .put("cropId", crop)
                                    .put("month", t.optInt("month"))
                                    .put("followUpDays", 7)
                            )
                        }
                    }
                ) {
                    Text(if (done) tr("\u2705 تم تسجيل الرش", "\u2705 Recorded") else stringResource(R.string.done))
                }
                if (!done) {
                    OutlinedButton(
                        onClick = {
                            skipped = !skipped
                            prefs.edit().putBoolean(skipKey, skipped).apply()
                        },
                        modifier = Modifier.weight(0.75f)
                    ) {
                        Text(if (skipped) tr("تراجع", "Undo") else tr("تخطي", "Skip"))
                    }
                }
            }
        }
    }
}

@Composable
private fun PrepGuideBox(tool: String, target: String, ar: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val visualProfile = LocalUiSettings.current.visualProfile()
    val phase by if (visualProfile.visualEffectsEnabled && visualProfile.animationsEnabled) {
        rememberInfiniteTransition(label = "prep").animateFloat(
            0f,
            1f,
            infiniteRepeatable(
                tween(visualProfile.durationMillis(2200).coerceAtLeast(1), easing = LinearEasing)
            ),
            label = "p"
        )
    } else rememberUpdatedState(0.5f)
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StepRow(1, tr("التذويب في جردل بره", "Pre-mix in a bucket"),
            tr("هات جردل فيه نصه مية نظيفة، حط الجرعة وقلّب كويس لحد ما تدوب خالص.", "Fill a bucket halfway with clean water, add the dose, and stir well."), phase)
        StepRow(2, tr("الإضافة للخزان", "Pour into the tank"),
            tr("املا خزان ($tool) لتلتينه مية، صب المحلول اللي دوبته، وبعدين كمّل المية.", "Fill the tank ($tool) 2/3 with water, add the mix, then top up."), phase)
        StepRow(3, tr("وقت الرش والجو", "Best spraying time"),
            tr("رش الصبح بدري أو آخر النهار في جو هادي من غير هوا شديد أو مطر.", "Spray early morning or late afternoon with calm wind and no rain."), phase)
        StepRow(4, tr("طريقة الرش", "Where to spray"),
            tr("ركّز على: $target. غطّي كويس من غير ما المبيد يقطّر على الأرض.", "Focus on: $target. Coat evenly without heavy runoff."), phase)
    }
}

@Composable
private fun StepRow(num: Int, title: String, desc: String, phase: Float) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.size(34.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val pulse = 1f + 0.14f * kotlin.math.sin((phase + num * 0.25f) * 6.2832f)
            drawCircle(Color(0xFF3DA35D).copy(alpha = 0.20f), 15.dp.toPx() * pulse, c)
            drawCircle(Color(0xFF1B5E3F), 11.dp.toPx(), c)
        }
        Column(Modifier.weight(1f)) {
            Text("$num. $title", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(desc, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Products(uid: String, name: String, ai: String, t: JSONObject, farm: Farm, ar: Boolean, low: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val prefs = LocalContext.current.prefs()
    val visualProfile = LocalUiSettings.current.visualProfile()
    var diy by remember(uid) { mutableStateOf(prefs.getBoolean("diy_$uid", false)) }
    var chosen by remember(uid) { mutableStateOf(prefs.getString("tier_$uid", null)) }
    var open by remember(uid) { mutableStateOf(true) }
    val availableTiers = t.optJSONObject("tiers")
    if (t.optBoolean("treatmentUnverified", false)) {
        Text(
            tr(
                "المادة المذكورة مستعادة من خطة قديمة وغير مراجعة؛ لا تستخدمها قبل مراجعة ملصق منتج مسجل ومهندس زراعي محلي.",
                "The ingredient is restored from an old, unverified plan; do not use it before checking a registered product label with a local agronomist."
            ),
            color = Color(0xFFD97706),
            style = MaterialTheme.typography.labelSmall
        )
        val labelProduct = availableTiers?.optJSONObject("label") ?: return
        key("${uid}_label") {
            ProductBox("${uid}_label", name, ai, labelProduct, farm, ar)
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to tr("جاهز", "Ready-made"), true to tr("تحضير يدوي", "DIY mix")).forEach { (v, label) ->
            FilterChip(diy == v, { diy = v; prefs.edit().putBoolean("diy_$uid", v).apply() }, { Text(label) })
        }
    }
    if (diy) {
        val parts = t.optJSONArray("diy")?.objects().orEmpty()
        if (parts.isEmpty()) Text(
            tr(
                "لا توجد خلطة معتمدة لهذا الرش بعد. لا تخلط من غير وصفة من مهندس زراعي.",
                "No approved recipe for this spray yet. Don't mix without one from an agronomist."
            )
        )
        parts.forEachIndexed { i, p -> ProductBox("${uid}_diy$i", name, ai, p, farm, ar) }
        return
    }
    val tiers = availableTiers ?: return
    val current = chosen ?: if (low) "budget" else "mid"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("best" to tr("أفضل", "Best"), "mid" to tr("متوسط", "Mid"), "budget" to tr("اقتصادي", "Budget")).forEach { (id, label) ->
            val p = tiers.optJSONObject(id) ?: return@forEach
            val on = current == id
            val brandName = p.optString(if (ar) "brandAr" else "brandEn").ifBlank { ai }
            val priceText = prefs.getString("price_${uid}_$id", null)
                ?: if (p.optBoolean("placeholder", false)) "" else p.optString("price")
            Card(
                Modifier.weight(1f).clickable {
                    open = !(on && open); chosen = id; prefs.edit().putString("tier_$uid", id).apply()
                },
                border = if (on) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
            ) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (on) MaterialTheme.colorScheme.primary else Color.Unspecified)
                    Text(
                        brandName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (priceText.isBlank()) {
                        Text(tr("السعر من العبوة", "Enter label price"), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    } else {
                        Text(
                            fmt(priceText.num(), ar, 0) + tr(" ج/عبوة", " EGP/pack"),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray
                        )
                    }
                }
            }
        }
    }
    AnimatedVisibility(
        visible = open,
        enter = if (visualProfile.animationsEnabled) {
            expandVertically(tween(visualProfile.durationMillis(280).coerceAtLeast(1))) +
                fadeIn(tween(visualProfile.durationMillis(280).coerceAtLeast(1)))
        } else androidx.compose.animation.EnterTransition.None,
        exit = if (visualProfile.animationsEnabled) {
            shrinkVertically(tween(visualProfile.durationMillis(200).coerceAtLeast(1))) +
                fadeOut(tween(visualProfile.durationMillis(200).coerceAtLeast(1)))
        } else androidx.compose.animation.ExitTransition.None
    ) {
        tiers.optJSONObject(current)?.let { key(current) { ProductBox("${uid}_$current", name, ai, it, farm, ar) } }
    }
}

@Composable
private fun ProductBox(slot: String, name: String, ai: String, p: JSONObject, farm: Farm, ar: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val trial = p.optBoolean("placeholder", false)
    fun load(k: String, json: String) =
        prefs.getString("${k}_$slot", null) ?: if (trial || p.isNull(json)) "" else p.optString(json)
    var rate by remember(slot) { mutableStateOf(load("rate", "rate")) }
    var pack by remember(slot) { mutableStateOf(load("pack", "packSize")) }
    var price by remember(slot) { mutableStateOf(load("price", "price")) }
    var basis by remember(slot) { mutableStateOf(load("basis", "basis")) }
    val defaultName = if (trial) "" else p.optString(if (ar) "brandAr" else "brandEn").ifBlank { ai }
    var productName by remember(slot) {
        mutableStateOf(prefs.getString("product_name_$slot", null) ?: defaultName)
    }
    var showInfo by remember { mutableStateOf(false) }
    fun save(k: String, v: String) = prefs.edit().putString("${k}_$slot", v).apply()

    val brand = productName.ifBlank {
        tr("اسم المنتج من الملصق", "Product name from label")
    }
    val unit = if (p.optString("unit") == "g") tr("جم", "g") else tr("مل", "ml")
    val d = dose(farm.area, farm.tank.num(), farm.water.num(), rate.num(), basis, pack.num(), price.num())

    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(brand) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ai.isNotBlank()) Text(
                        tr(
                            if (p.optBoolean("unverifiedPlanData")) "المادة المذكورة في الخطة (غير مراجعة): " else "المادة الفعالة: ",
                            if (p.optBoolean("unverifiedPlanData")) "Historical plan ingredient (unverified): " else "Active Ingredient: "
                        ) + ai
                    )
                    Text(tr("حجم العبوة المختارة: ", "Pack Size: ") + "${fmt(pack.num(), ar, 0)} $unit")
                    Text(tr("السعر التقريبي: ", "Approx. Price: ") + fmt(price.num(), ar, 0) + tr(" ج.م", " EGP"))
                    Text(tr("في التحضيرة الواحدة: ", "Per full tank batch: ") + "${fmt(d.perTank, ar)} $unit")
                    Text(tr("نصيحة أمان: استخدم الجرعة وفترة الأمان المكتوبتين على ملصق العبوة، ولا تخلط دون استشارة مهندس زراعي.",
                        "Safety note: Use only the product-label dose and PHI; do not mix without local agronomist advice."))
                }
            },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text(tr("إغلاق", "Close")) } }
        )
    }

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(brand, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { showInfo = true }) {
                    Icon(Icons.Default.Info, contentDescription = tr("معلومات العبوة", "Product info"), tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (ai.isNotBlank()) Text(
                tr(
                    if (p.optBoolean("unverifiedPlanData")) "المادة المذكورة في الخطة (غير مراجعة): " else "المادة الفعالة: ",
                    if (p.optBoolean("unverifiedPlanData")) "Historical plan ingredient (unverified): " else "Active: "
                ) + ai
            )
            if (trial) Text("\u26a0 " + tr("اكتب بيانات المنتج والجرعة والسعر من الملصق؛ لا توجد قيم معتمدة افتراضياً.",
                "Enter the product, dose, and price from its label; no approved defaults are available."),
                color = Color(0xFFD97706), style = MaterialTheme.typography.labelSmall)

            if (trial) {
                OutlinedTextField(
                    value = productName,
                    onValueChange = {
                        productName = it
                        prefs.edit().putString("product_name_$slot", it).apply()
                    },
                    label = { Text(tr("اسم المنتج على الملصق", "Product name on label")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(tr("اختر حجم العبوة أو اكتب الحجم يدوياً تحت:", "Pick pack size or enter custom below:"), style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("250", "500", "1000").forEach { sz ->
                        FilterChip(
                            selected = pack.num() == sz.toDouble(),
                            onClick = { pack = sz; save("pack", sz) },
                            label = { Text(digits(sz, ar) + " $unit") }
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(pack, tr("سعة العبوة ($unit)", "Custom Pack ($unit)"), Modifier.weight(1f)) { pack = it; save("pack", it) }
                NumField(price, tr("سعرها (ج)", "Price (EGP)"), Modifier.weight(1f)) { price = it; save("price", it) }
            }
            NumField(
                rate,
                if (trial) tr("الجرعة المكتوبة على الملصق ($unit)", "Dose from product label ($unit)")
                else tr("الجرعة ($unit)", "Dose ($unit)"),
                Modifier.fillMaxWidth()
            ) { rate = it; save("rate", it) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "per1L" to tr("لكل لتر", "per 1 L"),
                    "per100L" to tr("لكل 100 لتر", "per 100 L"),
                    "perFeddan" to tr("للفدان", "per feddan")
                ).forEach { (id, label) ->
                    FilterChip(basis == id, { basis = id; save("basis", id) }, { Text(label) })
                }
            }
            if (basis !in setOf("per1L", "per100L", "perFeddan")) {
                Text(
                    tr("اختر أساس الجرعة كما هو مكتوب على الملصق لإكمال الحساب.", "Select the dose basis exactly as shown on the label to calculate."),
                    color = Color(0xFFD97706),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (farm.water.num() <= 0)
                Text(tr("اكتب ماء الفدان في الأعلى لإكمال الحساب.", "Enter water per feddan at the top to finish the calculation."))

            Text(tr("عدد التحضيرات للأرض: ", "Total tank batches: ") + batchText(d.tanks, ar), fontWeight = FontWeight.SemiBold)
            Text(tr("في التحضيرة الواحدة: ", "Per full batch: ") + "${fmt(d.perTank, ar)} $unit (" +
                fmt(d.bottlesPerTank, ar, 2) + tr(" عبوة)", " packs)"))
            if (d.lastTankDose != null) {
                Text(tr("التحضيرة الأخيرة الناقصة: ", "Final partial batch: ") + "${fmt(d.lastTankDose, ar)} $unit", color = MaterialTheme.colorScheme.primary)
            }
            Text(tr("إجمالي المطلوب: ", "Total needed: ") + "${fmt(d.total, ar)} $unit")
            Text(tr("عدد العبوات للشراء: ", "Packs to buy: ") + fmt(d.bottles?.toDouble(), ar, 0))
            Text(tr("التكلفة التقديرية: ", "Estimated cost: ") + fmt(d.cost, ar, 0) + tr(" ج.م", " EGP"),
                style = MaterialTheme.typography.titleSmall)
            if (d.bottles != null) OutlinedButton({
                val note = if (trial) tr(" (مدخلات من ملصق المنتج)", " (product-label inputs)") else ""
                val line = "$name ($ai): $brand ${fmt(pack.num(), ar, 0)} $unit \u00d7 ${fmt(d.bottles.toDouble(), ar, 0)}$note"
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line), null))
            }) { Text(tr("مشاركة على واتساب", "Share")) }
        }
    }
}

/** Before Done: the risk. After Done: clean fruit or held blossoms. */
@Composable
private fun RiskArt(risk: String, crop: String, done: Boolean) {
    val visualProfile = LocalUiSettings.current.visualProfile()
    val phase by if (visualProfile.visualEffectsEnabled && visualProfile.animationsEnabled) {
        rememberInfiniteTransition(label = "risk").animateFloat(
            0f,
            1f,
            infiniteRepeatable(
                tween(visualProfile.durationMillis(2600).coerceAtLeast(1), easing = LinearEasing)
            ),
            label = "phase"
        )
    } else rememberUpdatedState(0.25f)
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        if (risk == "blossom") blossoms(phase, done) else fruit(crop, c, risk, phase, done)
        if (done) listOf(Offset(-80f, -25f), Offset(75f, -30f), Offset(68f, 28f)).forEachIndexed { i, o ->
            val s = (4 + 5 * kotlin.math.abs(kotlin.math.sin((phase + i / 3f) * 3.1416f))).dp.toPx()
            val at = c + Offset(o.x.dp.toPx(), o.y.dp.toPx())
            drawLine(Color(0xFFFFC107), at - Offset(s, 0f), at + Offset(s, 0f), 2.dp.toPx())
            drawLine(Color(0xFFFFC107), at - Offset(0f, s), at + Offset(0f, s), 2.dp.toPx())
        }
    }
}

private fun DrawScope.fruit(crop: String, c: Offset, risk: String, phase: Float, done: Boolean) {
    val u = 1.dp.toPx()
    val ripe = when (crop) { "banana" -> Color(0xFFFFD54F); "mango" -> Color(0xFFFFA726); else -> Color(0xFFFB8C00) }
    val skin = if (done) ripe else Color(0xFFA1887F)
    val k = if (!done && risk == "size") 0.62f else 1f
    val r = 40 * u * k
    if (crop == "banana") drawArc(skin, 20f, 140f, false, c - Offset(r * 1.3f, r * 1.6f), Size(r * 2.6f, r * 2.2f),
        style = Stroke(r * 0.55f, cap = StrokeCap.Round))
    else {
        val w = if (crop == "mango") r * 1.7f else r * 2f
        drawOval(skin, c - Offset(w / 2, r), Size(w, r * 2))
        drawOval(Color(0xFF43A047), c + Offset(0f, -r - 9 * u), Size(22 * u * k, 10 * u * k))
    }
    if (done) {
        drawCircle(Color.White.copy(alpha = 0.55f), 7 * u, c + Offset(-17 * u, -15 * u))
        val face = Color(0xFF3E2723)
        val y = if (crop == "banana") 18 * u else -5 * u
        drawCircle(face, 3 * u, c + Offset(-10 * u, y))
        drawCircle(face, 3 * u, c + Offset(10 * u, y))
        drawArc(face, 20f, 140f, false, c + Offset(-12 * u, y - 4 * u), Size(24 * u, 18 * u), style = Stroke(2.5f * u, cap = StrokeCap.Round))
        return
    }
    if (risk == "size") return
    val pulse = 1f + 0.25f * kotlin.math.sin(phase * 6.2832f)
    val y = if (crop == "banana") 22 * u else 0f
    listOf(-16f to -6f, 9f to 12f, 15f to -15f).forEach { (dx, dy) ->
        drawCircle(Color(0xFF4E342E), (if (risk == "rot") 8 else 5) * u * pulse, c + Offset(dx * u, dy * u + y))
    }
    if (risk == "pest") {
        val a = phase * 6.2832f
        val bug = c + Offset(kotlin.math.cos(a) * 62 * u, kotlin.math.sin(a) * 34 * u)
        drawOval(Color.Gray.copy(alpha = 0.6f), bug + Offset(-7 * u, -10 * u * pulse), Size(14 * u, 8 * u))
        drawCircle(Color(0xFF212121), 6 * u, bug)
        drawCircle(Color(0xFFD32F2F), 2 * u, bug + Offset(4 * u, -2 * u))
    }
}

private fun DrawScope.blossoms(phase: Float, done: Boolean) {
    val u = 1.dp.toPx()
    val branchY = size.height * 0.3f
    drawLine(Color(0xFF6D4C41), Offset(size.width * 0.15f, branchY), Offset(size.width * 0.85f, branchY), 7 * u, StrokeCap.Round)
    for (i in 0..4) {
        val x = size.width * (0.22f + i * 0.14f)
        val fall = if (!done && i % 2 == 0) (phase + i * 0.23f) % 1f else 0f
        val at = Offset(x + kotlin.math.sin(fall * 12f) * 8 * u, branchY + 14 * u + fall * size.height * 0.55f)
        if (fall == 0f) drawLine(Color(0xFF43A047), Offset(x, branchY), at, 3 * u)
        val petal = if (done) Color.White else Color(0xFFD7CCC8)
        for (p in 0..4) {
            val a = p * 1.2566f + fall * 6f
            drawCircle(petal.copy(alpha = 1f - fall * 0.7f), 6 * u, at + Offset(kotlin.math.cos(a) * 7 * u, kotlin.math.sin(a) * 7 * u))
        }
        drawCircle(Color(0xFFFFB300), 4 * u, at)
    }
}
