package com.agroplan
import android.Manifest
import android.content.Context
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

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.localized())
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        val plans = JSONArray(assets.open("plans.json").bufferedReader().use { it.readText() }).objects()
        setContent {
            val scheme = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFF3DA35D), background = Color(0xFF0F1512))
            else lightColorScheme(primary = Color(0xFF1B5E3F), background = Color(0xFFF6F8F5))
            MaterialTheme(colorScheme = scheme) { Home(plans) }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Home(plans: List<JSONObject>) {
        val month = Calendar.getInstance().get(Calendar.MONTH) + 1
        Scaffold(topBar = {
            var menu by remember { mutableStateOf(false) }
            TopAppBar(title = { Text(stringResource(R.string.app)) }, actions = {
                IconButton({ menu = true }) { Icon(Icons.Default.Settings, null) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.lang)) }, {
                        prefs().edit().putString("lang", if (lang() == "ar") "en" else "ar").apply()
                        recreate()
                    })
                }
            })
        }) { pad ->
            LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.padding(pad),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text(stringResource(R.string.sample), color = Color(0xFFC93B3B)) }
                items(plans.groupBy { it.getString("crop") }.values.toList()) { Crop(it, month) }
            }
        }
    }

    @Composable
    fun Crop(stages: List<JSONObject>, month: Int) {
        var young by remember { mutableStateOf(false) }
        var open by remember { mutableStateOf(false) }
        val plan = stages.first { (it.getString("stage") == "young") == young }
        Card(onClick = { open = !open }, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp).animateContentSize()) {
                Text(plan.getString(lang()), style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!young, { young = false }, { Text(stringResource(R.string.mature)) })
                    FilterChip(young, { young = true }, { Text(stringResource(R.string.young)) })
                }
                Text("${stringResource(R.string.month)}: $month")
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (m in 1..12) Box(Modifier.weight(1f).height(if (m == month) 14.dp else 8.dp)
                        .background(if (m <= month) Color(0xFF3DA35D) else Color.LightGray))
                }
                AnimatedVisibility(open) {
                    Column {
                        plan.getJSONArray("months").objects().first { it.getInt("month") == month }
                            .getJSONArray("treatments").objects().forEach { Treatment(it) }
                    }
                }
            }
        }
    }

    @Composable
    fun Treatment(t: JSONObject) {
        val key = "done_${Calendar.getInstance().get(Calendar.YEAR)}_${t.getString("id")}"
        var done by remember(key) { mutableStateOf(prefs().getBoolean(key, false)) }
        Text(t.getString(lang()), Modifier.padding(top = 12.dp))
        val colors = listOf(Color(0xFF3DA35D), Color(0xFFE09F3E), Color(0xFFC93B3B))
        val alts = t.getJSONArray("alts")
        for (i in 0 until alts.length()) Row(Modifier.padding(top = 4.dp)) {
            Box(Modifier.width(4.dp).height(20.dp).background(colors[i]))
            Text((if (i == 2) " ⚠ " else " ") + alts.getString(i))
        }
        Text(if (t.getBoolean("canMix")) "Mix: OK" else "⛔ Mix: ${t.getInt("gapDays")} d")
        if (t.has("safeForMango")) {
            val safe = t.getBoolean("safeForMango")
            Text(stringResource(if (safe) R.string.safe else R.string.unsafe), color = colors[if (safe) 0 else 2])
        }
        Button(enabled = !done, onClick = {
            done = true
            prefs().edit().putBoolean(key, true).apply()
            scheduleFollowUp(this, t)
        }) { Text(stringResource(R.string.done)) }
    }
}
