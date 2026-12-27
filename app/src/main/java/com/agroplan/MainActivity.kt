package com.agroplan
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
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

fun String.num() = map { if (it.isDigit()) Character.getNumericValue(it).toString() else if (it == '\u066b') "." else it.toString() }.joinToString("").toDoubleOrNull() ?: 0.0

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
                darkColorScheme(primary = Color(0xFF3DA35D), background = Color(0xFF0E1612), surface = Color(0xFF0E1612))
            else lightColorScheme(primary = Color(0xFF1B5E3F), background = Color(0xFFF4F7F2), surface = Color(0xFFF4F7F2))
            MaterialTheme(colorScheme = scheme) { App(crops) }
        }
    }

    private fun tr(ar: String, en: String) = if (lang() == "ar") ar else en
    private fun save(k: String, v: String) = prefs().edit().putString(k, v).apply()

    @Composable
    fun NotificationGateCard() {
        var dismissed by remember { mutableStateOf(prefs().getBoolean("notif_gate_dismissed", false)) }
        if (Build.VERSION.SDK_INT < 33 || notifGranted || dismissed) return
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    fun WeatherBanner() {
        val ar = lang() == "ar"
        var temp by remember { mutableStateOf(prefs().getString("w_temp", "")!!) }
        var wind by remember { mutableStateOf(prefs().getString("w_wind", "")!!) }
        var rain by remember { mutableStateOf(prefs().getString("w_rain", "")!!) }
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                try {
                    val json = JSONObject(URL("https://api.open-meteo.com/v1/forecast?latitude=30.30&longitude=31.74&current=temperature_2m,wind_speed_10m,precipitation").readText())
                    val cur = json.getJSONObject("current")
                    val t = cur.getDouble("temperature_2m").toInt().toString()
                    val w = cur.getDouble("wind_speed_10m").toInt().toString()
                    val r = cur.getDouble("precipitation").toString()
                    save("w_temp", t); save("w_wind", w); save("w_rain", r)
                    withContext(Dispatchers.Main) { temp = t; wind = w; rain = r }
                } catch (_: Exception) { }
            }
        }
        if (temp.isBlank()) return
        val windVal = wind.toDoubleOrNull() ?: 0.0
        val rainVal = rain.toDoubleOrNull() ?: 0.0
        val ok = windVal <= 15 && rainVal <= 0.1
        val msg = when {
            rainVal > 0.1 -> tr("استنى: في مطر هيغسل الرش", "Hold off: rain may wash away spray")
            windVal > 15 -> tr("استنى: الهوا شديد ($wind كم/س)", "Hold off: high wind ($wind km/h)")
            else -> tr("الجو مناسب للرش دلوقتي", "Good weather to spray now")
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = if (ok) Color(0xFF1B5E3F).copy(alpha = 0.14f) else Color(0xFFC93B3B).copy(alpha = 0.14f))
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text((if (ok) "\u2705 " else "\u26a0\ufe0f ") + msg, fontWeight = FontWeight.SemiBold, color = if (ok) Color(0xFF1B5E3F) else Color(0xFFC93B3B))
                Text("${digits(temp, ar)}\u00b0C | ${digits(wind, ar)} km/h", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun App(crops: List<JSONObject>) {
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        val crop = crops.firstOrNull { it.getString("id") == selected }
        BackHandler(crop != null) { selected = null }
        Scaffold(topBar = {
            TopAppBar(
                title = { Text("\uD83C\uDF3F " + (crop?.getString(lang()) ?: stringResource(R.string.app))) },
                navigationIcon = { if (crop != null) TextButton({ selected = null }) { Text(tr("رجوع", "Back")) } },
                actions = {
                    IconButton({ save("lang", if (lang() == "ar") "en" else "ar"); recreate() }) {
                        Icon(Icons.Default.Settings, stringResource(R.string.lang))
                    }
                }
            )
        }) { pad ->
            Column(
                Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NotificationGateCard()
                WeatherBanner()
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
        Row(
            Modifier.fillMaxWidth().height(130.dp).background(Brush.linearGradient(colors), RoundedCornerShape(22.dp))
                .clickable(onClick = open).padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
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
        val owned = remember { mutableStateListOf<String>().apply { addAll(prefs().getStringSet("var_$id", emptySet())!!) } }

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
