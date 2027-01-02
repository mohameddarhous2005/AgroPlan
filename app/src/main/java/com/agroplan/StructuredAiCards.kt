package com.agroplan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

data class CropRecommendationCard(
    val name: String,
    val harvestMonth: String,
    val cycleDays: String,
    val inputCost: String,
    val weatherRisk: String,
    val reason: String,
    val warning: String
)

data class SprayAdviceCard(
    val issue: String,
    val action: String,
    val timing: String,
    val warning: String
)

object StructuredAiCardParser {
    private val unsafeTreatmentText = Regex(
        "(?i)(مبيد|دواء|مادة فعالة|جرعة|خلط|فترة الأمان|فترة الامان|رشاش|رشة|رش\\b|PHI|active ingredient|pesticide|dosage|dose|tank mix)"
    )

    fun cropRecommendations(raw: String): List<CropRecommendationCard> {
        val jsonCards = try {
            val clean = unwrapFence(raw)
            val array = when {
                clean.startsWith("[") -> JSONArray(clean)
                clean.startsWith("{") -> JSONObject(clean).optJSONArray("recommendations") ?: JSONArray()
                else -> JSONArray()
            }
            (0 until array.length()).mapNotNull { index ->
                val row = array.optJSONObject(index) ?: return@mapNotNull null
                safeNonChemical(row.optString("name")).takeIf(String::isNotBlank)?.let { name ->
                    CropRecommendationCard(
                        name = name,
                        harvestMonth = safeNonChemical(row.optString("harvestMonth")),
                        cycleDays = safeNonChemical(row.optString("cycleDays")),
                        inputCost = safeNonChemical(row.optString("inputCost")),
                        weatherRisk = safeNonChemical(row.optString("weatherRisk")),
                        reason = safeNonChemical(row.optString("reason")),
                        warning = safeNonChemical(row.optString("warning"))
                    )
                }
            }.take(3)
        } catch (_: Exception) {
            emptyList()
        }
        if (jsonCards.isNotEmpty()) return jsonCards
        return raw.lines().mapNotNull { line ->
            val cleaned = safeNonChemical(line)
            if (cleaned.isBlank()) return@mapNotNull null
            val body = cleaned.replace(Regex("^\\s*(?:[-*•]|\\d+[.)、])\\s*"), "")
            val title = body.substringBefore("—").substringBefore(":").trim()
                .ifBlank { body.take(42) }
            CropRecommendationCard(
                name = title,
                harvestMonth = "",
                cycleDays = "",
                inputCost = "",
                weatherRisk = "",
                reason = body.removePrefix(title).trimStart(' ', ':', '—', '-').take(240),
                warning = ""
            )
        }.distinctBy { it.name.lowercase() }.take(3)
    }

    fun sprayAdvice(raw: String): SprayAdviceCard {
        val parsed = try {
            val clean = unwrapFence(raw)
            if (clean.startsWith("{")) JSONObject(clean) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        val lines = if (parsed.length() == 0) raw.lines().map(String::clean) else emptyList()
        fun safe(value: String): String =
            value.lines().filterNot { unsafeTreatmentText.containsMatchIn(it) }
                .joinToString(" ").clean().take(300)

        fun field(jsonKey: String, vararg labels: String): String {
            val fromJson = safe(parsed.optString(jsonKey).trim())
            if (fromJson.isNotBlank()) return fromJson
            val line = lines.firstOrNull { item ->
                labels.any { item.startsWith("$it:", ignoreCase = true) || item.startsWith("$it：") }
            } ?: return ""
            return safe(line.substringAfter(':').substringAfter('：'))
        }

        return SprayAdviceCard(
            issue = field("issue", "الحالة", "المشكلة", "issue", "condition"),
            action = field("action", "الإجراء", "المتابعة", "action", "scouting"),
            timing = field("timing", "التوقيت", "timing"),
            warning = field("warning", "تحذير", "ملاحظة", "warning")
        )
    }

    private fun unwrapFence(raw: String): String =
        raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()

    private fun safeNonChemical(value: String): String =
        value.lines().filterNot { unsafeTreatmentText.containsMatchIn(it) }
            .joinToString(" ").clean().take(300)

    private fun String.clean(): String = trim()
        .replace(Regex("^#+\\s*"), "")
        .replace("**", "")
        .replace("__", "")
        .replace(Regex("\\s+"), " ")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CropRecommendationDeck(raw: String, arabic: Boolean, modifier: Modifier = Modifier) {
    val cards = remember(raw) { StructuredAiCardParser.cropRecommendations(raw) }
    if (cards.isEmpty()) {
        Text(
            if (arabic) "لم يصل ترشيح منظم؛ جرّب تحديث التوقع." else "No structured recommendations were returned; try refreshing.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val pager = rememberPagerState(pageCount = { cards.size })
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pager,
            pageSpacing = 10.dp,
            modifier = Modifier.fillMaxWidth().height(190.dp)
        ) { page ->
            val item = cards[page]
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                )
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "${page + 1}. ${item.name}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val metrics = listOfNotNull(
                        item.harvestMonth.takeIf(String::isNotBlank)?.let {
                            (if (arabic) "الجمع المتوقع: " else "Harvest: ") + it
                        },
                        item.cycleDays.takeIf(String::isNotBlank)?.let {
                            (if (arabic) "الدورة: " else "Cycle: ") + it
                        },
                        item.inputCost.takeIf(String::isNotBlank)?.let {
                            (if (arabic) "تكلفة المدخلات: " else "Input cost: ") + it
                        }
                    )
                    metrics.forEach { Text(it, style = MaterialTheme.typography.labelMedium) }
                    if (item.weatherRisk.isNotBlank()) {
                        Text(
                            (if (arabic) "مخاطر الطقس: " else "Weather risk: ") + item.weatherRisk,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (item.reason.isNotBlank()) Text(item.reason, style = MaterialTheme.typography.bodySmall)
                    if (item.warning.isNotBlank()) {
                        Text(
                            (if (arabic) "تنبيه: " else "Caution: ") + item.warning,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            cards.indices.forEach { index ->
                androidx.compose.foundation.layout.Box(
                    Modifier.padding(horizontal = 3.dp).height(8.dp).clip(CircleShape)
                        .background(
                            if (pager.currentPage == index) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                        .padding(horizontal = if (pager.currentPage == index) 10.dp else 4.dp)
                )
            }
        }
    }
}

@Composable
fun StructuredSprayAdvice(raw: String, arabic: Boolean, modifier: Modifier = Modifier) {
    val card = remember(raw) { StructuredAiCardParser.sprayAdvice(raw) }
    val profile = LocalUiSettings.current.visualProfile()
    var expanded by remember(raw) { mutableStateOf(false) }
    val target = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
    else MaterialTheme.colorScheme.surface
    val background by animateColorAsState(
        targetValue = target,
        animationSpec = tween(profile.durationMillis(220).coerceAtLeast(1)),
        label = "advice-card"
    )
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = background),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                card.issue.ifBlank { if (arabic) "مراجعة ميدانية" else "Field review" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            if (card.action.isNotBlank()) Text(card.action, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.End)) {
                Text(if (expanded) {
                    if (arabic) "تفاصيل أقل" else "Show less"
                } else {
                    if (arabic) "التوقيت والتحذيرات" else "Timing and cautions"
                })
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(profile.durationMillis(160).coerceAtLeast(1))),
                exit = fadeOut(tween(profile.durationMillis(120).coerceAtLeast(1)))
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (card.timing.isNotBlank()) Text(card.timing, style = MaterialTheme.typography.labelMedium)
                    if (card.warning.isNotBlank()) {
                        Text(card.warning, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Text(
                if (arabic) "إرشاد ميداني فقط؛ لا يحدد دواءً أو جرعة أو فترة أمان. راجع مرجعاً رسمياً وملصق المنتج."
                else "Field guidance only; no product, dosage, or PHI is prescribed. Check an official source and product label.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
