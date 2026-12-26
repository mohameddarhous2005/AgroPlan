package com.agroplan
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.Calendar

/** Shared inputs for every crop and every spray. */
data class Farm(val feddan: String, val kirat: String, val tank: String, val water: String) {
    val area get() = (feddan.num() + kirat.num() / 24).coerceAtLeast(0.0)
}

@Composable
fun NumField(value: String, label: String, modifier: Modifier, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier)

@Composable
fun FarmCard(farm: Farm, ar: Boolean, onChange: (Farm) -> Unit) {
    fun tr(a: String, e: String) = if (ar) a else e
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(farm.feddan, tr("فدان", "Feddan"), Modifier.weight(1f)) { onChange(farm.copy(feddan = it)) }
                NumField(farm.kirat, tr("قيراط", "Qirat"), Modifier.weight(1f)) { onChange(farm.copy(kirat = it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(farm.tank, tr("خزان الموتور (لتر)", "Motor tank (L)"), Modifier.weight(1f)) { onChange(farm.copy(tank = it)) }
                NumField(farm.water, tr("ماء الفدان (لتر)", "Water L/feddan"), Modifier.weight(1f)) { onChange(farm.copy(water = it)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("200", "300", "600").forEach {
                    FilterChip(farm.tank.num() == it.toDouble(), { onChange(farm.copy(tank = it)) },
                        { Text(digits(it, ar) + tr(" لتر", " L")) })
                }
            }
        }
    }
}

@Composable
fun SprayCard(crop: String, icon: String, t: JSONObject, farm: Farm, ar: Boolean, low: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val ctx = LocalContext.current
    val ai = t.getString("activeIngredient")
    val name = t.getString(if (ar) "ar" else "en")
    val uid = "${crop}_${t.getInt("month")}_${t.getString("en")}"
    val key = "done_${Calendar.getInstance().get(Calendar.YEAR)}_$uid"
    var done by remember(key) { mutableStateOf(ctx.prefs().getBoolean(key, false)) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (ai.isNotEmpty()) {
                Text(tr("الحساب على: ", "Calculated for: ") + fmt(farm.area, ar, 2) + tr(" فدان | خزان الموتور: ", " feddan | Motor Tank: ") +
                    fmt(farm.tank.num(), ar, 0) + tr(" لتر", " L"), style = MaterialTheme.typography.labelLarge)
                RiskArt(t.optString("risk", "pest"), crop, done)
            }
            Text(tr("السبب: ", "Why: ") + t.getString(if (ar) "whyAr" else "whyEn"))
            val expected = t.getString(if (ar) "expectedAr" else "expectedEn")
            if (expected.isNotEmpty()) Text(tr("النتيجة المتوقعة: ", "Expected result: ") + expected)
            if (ai.isNotEmpty()) {
                Text(tr("المادة الفعالة: ", "Active ingredient: ") + ai, color = MaterialTheme.colorScheme.primary)
                if (t.getString("irrigation") == "after") Text("💧 " + tr("رش بعد الري والأرض رطبة", "Spray after irrigation, on moist soil"))
                if (crop == "mandarin") Text(stringResource(R.string.unsafe), color = Color(0xFFC93B3B))
                Products(uid, name, ai, t, farm, ar, low)
            }
            Button(enabled = !done, onClick = {
                done = true
                ctx.prefs().edit().putBoolean(key, true).apply()
                if (ai.isNotEmpty()) scheduleFollowUp(ctx, JSONObject(t.toString()).put("id", uid).put("followUpDays", 7))
            }) { Text(stringResource(R.string.done)) }
        }
    }
}

@Composable
private fun Products(uid: String, name: String, ai: String, t: JSONObject, farm: Farm, ar: Boolean, low: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val prefs = LocalContext.current.prefs()
    var diy by remember(uid) { mutableStateOf(prefs.getBoolean("diy_$uid", false)) }
    var chosen by remember(uid) { mutableStateOf(prefs.getString("tier_$uid", null)) }
    var open by remember(uid) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to tr("جاهز", "Ready-made"), true to tr("تحضير يدوي", "DIY mix")).forEach { (v, label) ->
            FilterChip(diy == v, { diy = v; prefs.edit().putBoolean("diy_$uid", v).apply() }, { Text(label) })
        }
    }
    if (diy) {
        // Only recipes written into plans.json are shown; none are generated by the app.
        val parts = t.optJSONArray("diy")?.objects().orEmpty()
        if (parts.isEmpty()) Text(tr("لا توجد خلطة معتمدة لهذا الرش بعد. لا تخلط من غير وصفة من مهندس زراعي.",
            "No approved recipe for this spray yet. Don't mix without one from an agronomist."))
        parts.forEachIndexed { i, p -> ProductBox("${uid}_diy$i", name, ai, p, farm, ar) }
        return
    }
    val tiers = t.optJSONObject("tiers") ?: return
    val current = chosen ?: if (low) "budget" else "mid"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("best" to tr("أفضل", "Best"), "mid" to tr("متوسط", "Mid"), "budget" to tr("اقتصادي", "Budget")).forEach { (id, label) ->
            val p = tiers.optJSONObject(id) ?: return@forEach
            val on = current == id
            Card(Modifier.weight(1f).clickable {
                open = !(on && open); chosen = id; prefs.edit().putString("tier_$uid", id).apply()
            }, border = if (on) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null) {
                Column(Modifier.padding(8.dp)) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    val price = (prefs.getString("price_${uid}_$id", null) ?: p.optString("price")).num()
                    Text(fmt(price, ar, 0) + tr(" ج/عبوة", " EGP/pack"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    AnimatedVisibility(open) {
        tiers.optJSONObject(current)?.let { key(current) { ProductBox("${uid}_$current", name, ai, it, farm, ar) } }
    }
}

@Composable
private fun ProductBox(slot: String, name: String, ai: String, p: JSONObject, farm: Farm, ar: Boolean) {
    fun tr(a: String, e: String) = if (ar) a else e
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    // A value typed on the phone overrides plans.json.
    fun load(k: String, json: String) = prefs.getString("${k}_$slot", null) ?: if (p.isNull(json)) "" else p.optString(json)
    var rate by remember(slot) { mutableStateOf(load("rate", "rate")) }
    var pack by remember(slot) { mutableStateOf(load("pack", "packSize")) }
    var price by remember(slot) { mutableStateOf(load("price", "price")) }
    var per100 by remember(slot) { mutableStateOf(load("basis", "basis") != "perFeddan") }
    fun save(k: String, v: String) = prefs.edit().putString("${k}_$slot", v).apply()

    val brand = p.optString(if (ar) "brandAr" else "brandEn")
    val unit = if (p.optString("unit") == "g") tr("جم", "g") else tr("مل", "ml")
    val trial = p.optBoolean("placeholder", false)
    val d = dose(farm.area, farm.tank.num(), farm.water.num(), rate.num(), per100, pack.num(), price.num())

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(brand, style = MaterialTheme.typography.titleMedium)
            Text(tr("المادة الفعالة: ", "Active: ") + ai)
            if (trial) Text("⚠ " + tr("اسم وحجم وسعر تجريبي، عدّله بالحقيقي", "Placeholder brand, pack and price: replace with real ones"),
                color = Color(0xFFC93B3B))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumField(pack, tr("العبوة ($unit)", "Pack ($unit)"), Modifier.weight(1f)) { pack = it; save("pack", it) }
                NumField(price, tr("سعرها (ج)", "Price (EGP)"), Modifier.weight(1f)) { price = it; save("price", it) }
            }
            NumField(rate, tr("الجرعة من الملصق ($unit)", "Label dose ($unit)"), Modifier.fillMaxWidth()) { rate = it; save("rate", it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to tr("لكل ١٠٠ لتر", "per 100 L"), false to tr("للفدان", "per feddan")).forEach { (v, label) ->
                    FilterChip(per100 == v, { per100 = v; save("basis", if (v) "per100L" else "perFeddan") }, { Text(label) })
                }
            }
            if (rate.num() <= 0) Text(tr("اكتب الجرعة المكتوبة على ملصق العبوة لحساب الكميات.", "Enter the dose printed on the label to get quantities."))
            else if (farm.water.num() <= 0) Text(tr("اكتب ماء الفدان في الأعلى لإكمال الحساب.", "Enter water per feddan at the top to finish the calculation."))
            val tanks = if (farm.water.num() > 0 && farm.tank.num() > 0) farm.area * farm.water.num() / farm.tank.num() else null
            Text(tr("عدد الخزانات: ", "Tank loads: ") + fmt(tanks, ar))
            Text(tr("الجرعة لكل خزان: ", "Dose per tank: ") + "${fmt(d.perTank, ar)} $unit (" +
                fmt(d.bottlesPerTank, ar, 2) + tr(" عبوة)", " packs)"))
            Text(tr("إجمالي المطلوب: ", "Total needed: ") + "${fmt(d.total, ar)} $unit")
            Text(tr("عدد العبوات: ", "Packs to buy: ") + fmt(d.bottles?.toDouble(), ar, 0))
            Text(tr("التكلفة التقديرية: ", "Estimated cost: ") + fmt(d.cost, ar, 0) + tr(" ج.م", " EGP"),
                style = MaterialTheme.typography.titleSmall)
            if (d.bottles != null) OutlinedButton({
                val note = if (trial) tr(" (منتج وسعر تجريبي)", " (placeholder product and price)") else ""
                val line = "$name ($ai): $brand ${fmt(pack.num(), ar, 0)} $unit × ${fmt(d.bottles.toDouble(), ar, 0)}$note"
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line), null))
            }) { Text(tr("مشاركة على واتساب", "Share")) }
        }
    }
}

/** Before Done: the risk. After Done: clean fruit or held blossoms. */
@Composable
private fun RiskArt(risk: String, crop: String, done: Boolean) {
    val phase by rememberInfiniteTransition(label = "risk").animateFloat(0f, 1f,
        infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "phase")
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
