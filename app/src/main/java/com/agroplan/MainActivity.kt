package com.agroplan
import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

fun Context.prefs() = getSharedPreferences("agro", Context.MODE_PRIVATE)
fun Context.lang() = prefs().getString("lang", "ar")!!
fun Context.localized(): Context {
    val c = Configuration(resources.configuration)
    c.setLocale(Locale(lang())); c.setLayoutDirection(Locale(lang()))
    return createConfigurationContext(c)
}
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

fun String.num() = map { if (it.isDigit()) Character.getNumericValue(it).toString() else if (it == '٫') "." else it.toString() }.joinToString("").toDoubleOrNull() ?: 0.0

class MainActivity : ComponentActivity() {
    private var today by mutableStateOf(Calendar.getInstance())
    override fun onResume() { super.onResume(); today = Calendar.getInstance() }
    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val crops = JSONArray(assets.open("plans.json").bufferedReader().use { it.readText() }).objects()
        setContent {
            val scheme = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFF3DA35D), background = Color(0xFF0E1612), surface = Color(0xFF0E1612))
            else lightColorScheme(primary = Color(0xFF1B5E3F), background = Color(0xFFF4F7F2), surface = Color(0xFFF4F7F2))
            MaterialTheme(colorScheme = scheme) { App(crops) }
        }
    }

    private fun tr(ar: String, en: String) = if (lang() == "ar") ar else en
    private fun save(k: String, v: String) = prefs().edit().putString(k, v).apply()

    @Composable
    fun Field(key: String, label: String, onChange: () -> Unit = {}) {
        var v by remember(key) { mutableStateOf(prefs().getString(key, "")!!) }
        OutlinedTextField(v, { v = it; save(key, it); onChange() }, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun App(crops: List<JSONObject>) {
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        val crop = crops.firstOrNull { it.getString("id") == selected }
        BackHandler(crop != null) { selected = null }
        Scaffold(topBar = {
            TopAppBar(title = { Text("🌿 " + (crop?.getString(lang()) ?: stringResource(R.string.app))) },
                navigationIcon = { if (crop != null) TextButton({ selected = null }) { Text(tr("رجوع", "Back")) } },
                actions = {
                    IconButton({ save("lang", if (lang() == "ar") "en" else "ar"); recreate() }) {
                        Icon(Icons.Default.Settings, stringResource(R.string.lang))
                    }
                })
        }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (crop == null) crops.forEach { Block(it) { selected = it.getString("id") } }
                else key(selected) { Detail(crop) }
            }
        }
    }

    @Composable
    fun Block(c: JSONObject, open: () -> Unit) {
        val colors = when (c.getString("id")) {
            "orange" -> listOf(Color(0xFFB45309), Color(0xFFE09F3E))
            "mandarin" -> listOf(Color(0xFF9A3412), Color(0xFF3F7D3A))
            "mango" -> listOf(Color(0xFF1B5E3F), Color(0xFFB8860B))
            else -> listOf(Color(0xFF14532D), Color(0xFF3DA35D))
        }
        Row(Modifier.fillMaxWidth().height(130.dp).background(Brush.linearGradient(colors), RoundedCornerShape(22.dp))
            .clickable(onClick = open).padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(c.getString(lang()), color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Text(c.getString("icon"), style = MaterialTheme.typography.displayMedium)
        }
    }

    @Composable
    fun Detail(c: JSONObject) {
        val id = c.getString("id")
        val month = today.get(Calendar.MONTH) + 1
        var full by rememberSaveable { mutableStateOf(false) }
        var low by remember { mutableStateOf(prefs().getBoolean("low_$id", false)) }
        var young by remember { mutableStateOf(prefs().getBoolean("young_$id", false)) }
        var rev by remember { mutableStateOf(0) }
        val owned = remember { mutableStateListOf<String>().apply { addAll(prefs().getStringSet("var_$id", emptySet())!!) } }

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

        Text(tr("مساحة الأرض", "Plot area"), style = MaterialTheme.typography.titleMedium)
        var plots by remember { mutableStateOf(prefs().getInt("plots_$id", 1)) }
        for (p in 0 until plots) {
            Field("f_${id}_$p", tr("فدان (قطعة ${p + 1})", "Feddan (plot ${p + 1})")) { rev++ }
            Field("k_${id}_$p", tr("قيراط", "Kirat")) { rev++ }
        }
        OutlinedButton({ plots++; prefs().edit().putInt("plots_$id", plots).apply() }) { Text("+ " + tr("قطعة أرض", "Plot")) }
        val area = rev.let { (0 until plots).sumOf { p ->
            prefs().getString("f_${id}_$p", "")!!.num() + prefs().getString("k_${id}_$p", "")!!.num() / 24 } }
        Text(tr("الإجمالي (فدان): ", "Total feddan: ") + "%.2f".format(area))

        val all = c.getJSONArray("plan").objects() +
            c.getJSONArray("extras").objects().filter { it.getString("variety") in owned }
        val list = all.filter {
            it.getInt("month") == month && !(young && it.getBoolean("matureOnly")) &&
                !(low && it.getString("priority") != "essential")
        }
        Track(c.getString("icon"), month)
        if (list.isEmpty()) Text(tr("لا يوجد رش مطلوب", "No spray needed"))
        list.forEach { Treatment(id, it, area) }
        OutlinedButton({ full = !full }) { Text(tr("الخطة كاملة", "Full Plan") + if (full) " ▲" else " ▼") }
        if (full) for (m in 1..12) {
            val items = all.filter {
                it.getInt("month") == m && !(young && it.getBoolean("matureOnly")) &&
                    !(low && it.getString("priority") != "essential")
            }
            val faded = Modifier.alpha(if (m < month) 0.45f else 1f)
            Text(tr("شهر $m", "Month $m") + if (m > month) " 🔒" else "", faded, style = MaterialTheme.typography.titleSmall)
            if (items.isEmpty()) Text(tr("لا يوجد رش", "No spray needed"), faded)
            items.forEach {
                val isDone = prefs().getBoolean("done_${today.get(Calendar.YEAR)}_${id}_${m}_${it.getString("en")}", false)
                val mark = if (isDone) "✅" else if (m < month) tr("(لم يُسجّل)", "(not recorded)") else if (m == month) "⏳" else ""
                Text("${it.getString(lang())} $mark", faded)
            }
        }
        Text(tr("إرشادات عامة غير معتمدة: اتبع ملصق العبوة وفترة الأمان، وراجع مهندسًا زراعيًا.",
            "General unverified guidance: follow the product label and pre-harvest interval, and ask an agronomist."),
            color = Color(0xFFC93B3B))
    }

    @Composable
    fun Track(icon: String, month: Int) {
        val day = today.get(Calendar.DAY_OF_MONTH)
        val days = today.getActualMaximum(Calendar.DAY_OF_MONTH)
        val f = (day.toFloat() / days).coerceIn(0.01f, 0.99f)
        Text(tr("الشهر $month — يوم $day من $days", "Month $month, day $day of $days"),
            style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(f).height(10.dp).background(Color(0xFF3DA35D), RoundedCornerShape(5.dp)))
            Text(icon, style = MaterialTheme.typography.headlineSmall)
            Box(Modifier.weight(1f - f).height(6.dp).background(Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(3.dp)))
        }
    }

    @Composable
    fun Treatment(crop: String, t: JSONObject, area: Double) {
        val ai = t.getString("activeIngredient")
        val name = t.getString(lang())
        val uid = "${crop}_${t.getInt("month")}_${t.getString("en")}"
        val key = "done_${Calendar.getInstance().get(Calendar.YEAR)}_$uid"
        var done by remember(key) { mutableStateOf(prefs().getBoolean(key, false)) }
        var rev by remember(uid) { mutableStateOf(0) }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(tr("السبب: ", "Why: ") + t.getString(tr("whyAr", "whyEn")))
                val expected = t.getString(tr("expectedAr", "expectedEn"))
                if (expected.isNotEmpty()) Text(tr("النتيجة المتوقعة: ", "Expected result: ") + expected)
                if (ai.isNotEmpty()) {
                    Text(tr("المادة الفعالة: ", "Active ingredient: ") + ai, color = MaterialTheme.colorScheme.primary)
                    if (t.getString("irrigation") == "after") Text("💧 " + tr("رش بعد الري والأرض رطبة", "Spray after irrigation, on moist soil"))
                    if (crop == "mandarin") Text(stringResource(R.string.unsafe), color = Color(0xFFC93B3B))
                    Field("dose_$uid", tr("الجرعة للفدان من الملصق (مل/جم)", "Label dose per feddan (ml/g)")) { rev++ }
                    Field("pack_$uid", tr("حجم العبوة (مل/جم)", "Pack size (ml/g)")) { rev++ }
                    val total = rev.let { area * prefs().getString("dose_$uid", "")!!.num() }
                    val pack = prefs().getString("pack_$uid", "")!!.num()
                    if (total > 0 && pack > 0) {
                        val line = "$name ($ai): ${kotlin.math.ceil(total / pack - 1e-9).toInt()} × ${pack.toInt()}"
                        Text(line)
                        OutlinedButton({
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line)
                            startActivity(Intent.createChooser(send, null))
                        }) { Text(tr("مشاركة على واتساب", "Share")) }
                    }
                }
                Button(enabled = !done, onClick = {
                    done = true
                    prefs().edit().putBoolean(key, true).apply()
                    if (ai.isNotEmpty()) scheduleFollowUp(this@MainActivity, JSONObject(t.toString()).put("id", uid).put("followUpDays", 7))
                }) { Text(stringResource(R.string.done)) }
            }
        }
    }
}
