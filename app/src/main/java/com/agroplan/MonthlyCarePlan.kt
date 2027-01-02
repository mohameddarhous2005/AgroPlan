package com.agroplan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class MonthlyCareCategory(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val bodyAr: String,
    val bodyEn: String,
    val glossaryTerms: List<String>
)

object MonthlyCarePlanLogic {
    const val IRRIGATION = "irrigation"
    const val NUTRITION = "nutrition"
    const val OPERATIONS = "operations"
    const val SPRAY = "spray"
    val CATEGORY_IDS = listOf(IRRIGATION, NUTRITION, OPERATIONS, SPRAY)

    fun categories(
        cropId: String,
        month: Int,
        savedTasks: List<String>,
        salinitySeverity: String,
        salinityConcern: String
    ): List<MonthlyCareCategory> {
        require(month in 1..12)
        val hotSeason = month in 5..9
        val irrigationAr = if (hotSeason) {
            "في الحر، راقب رطوبة منطقة الجذور وحالة النبات والطقس، واضبط الري حسب نوع الأرض وطريقة الري؛ ما فيش عدد أيام ثابت ينفع لكل أرض."
        } else {
            "مع برودة الجو، راقب رطوبة منطقة الجذور قبل الري وتجنب بقاء الماء واقفاً حولها؛ عدّل الكمية حسب المطر والتربة."
        }
        val irrigationEn = if (hotSeason) {
            "In hot weather, check root-zone moisture, plant condition, and weather; adjust irrigation to soil and method rather than using a fixed interval."
        } else {
            "In cooler weather, check root-zone moisture before watering and avoid standing water; adjust for rain and soil."
        }
        val salinityFlagged = salinitySeverity in setOf("moderate", "high") ||
            salinityConcern == "suspected"
        val safeIrrigationAr = if (salinityFlagged) {
            "$irrigationAr لا تعمل غسيلاً للأملاح قبل تحليل الماء والتربة والتأكد من الصرف."
        } else irrigationAr
        val safeIrrigationEn = if (salinityFlagged) {
            "$irrigationEn Do not leach salts before testing water and soil and confirming drainage."
        } else irrigationEn
        val nutritionAr = buildString {
            append("راجع نمو النبات ونتيجة تحليل التربة والمياه؛ لا يحدد التطبيق عناصر أو جرعات من غير تحليل ومرجع محلي.")
            if (month in setOf(12, 1, 2)) {
                append(" خدمة شتوية أو كمبوست تُختار حسب التحليل وحالة النبات.")
            }
            if (salinityFlagged) {
                append(" اختر سماداً مناسباً لمؤشر الملوحة حسب التحليل والملصق؛ الجبس لا يُستخدم إلا عند ثبوت الصودية وبإرشاد مختص.")
            }
        }
        val nutritionEn = buildString {
            append("Check plant growth and soil and water tests; this app does not set nutrient rates without an analysis and local reference.")
            if (month in setOf(12, 1, 2)) {
                append(" Choose winter organic-matter service only for the tested soil and plant condition.")
            }
            if (salinityFlagged) {
                append(" Select fertilizer salt index from test results and the label; use gypsum only for confirmed sodicity with specialist advice.")
            }
        }
        val operations = operations(cropId, month)
        val sprayAr = if (savedTasks.isEmpty()) {
            "لا يوجد رش وقائي روتيني مسجل لهذا الشهر — ركّز على متابعة النبات والري والتسميد والخدمة."
        } else {
            "توجد مهام مسجلة أدناه؛ راجع مصدرها وملصق المنتج مع مهندس زراعي قبل أي معاملة."
        }
        val sprayEn = if (savedTasks.isEmpty()) {
            "No routine preventive spray is recorded this month; focus on scouting, irrigation, nutrition, and field service."
        } else {
            "Tasks are listed below; verify their source and the product label with an agronomist before any application."
        }
        val savedTaskNoteAr = savedTasks.takeIf { it.isNotEmpty() }
            ?.joinToString("، ", prefix = "المهام المسجلة: ")
            .orEmpty()
        val savedTaskNoteEn = savedTasks.takeIf { it.isNotEmpty() }
            ?.joinToString(", ", prefix = "Recorded tasks: ")
            .orEmpty()

        return listOf(
            MonthlyCareCategory(
                IRRIGATION,
                "الري والتعطيش",
                "Irrigation and drying-off",
                safeIrrigationAr,
                safeIrrigationEn,
                listOf(AgroGlossary.IRRIGATION, AgroGlossary.DRYING_OFF, AgroGlossary.LEACHING)
            ),
            MonthlyCareCategory(
                NUTRITION,
                "التسميد والتغذية",
                "Fertilization and nutrition",
                nutritionAr,
                nutritionEn,
                listOf(AgroGlossary.FERTILIZATION, AgroGlossary.ACTIVE_INGREDIENT)
            ),
            MonthlyCareCategory(
                OPERATIONS,
                "الخدمة والعمليات",
                "Field operations",
                operations.first,
                operations.second,
                operations.third
            ),
            MonthlyCareCategory(
                SPRAY,
                "الرش والوقاية",
                "Spraying and prevention",
                "$sprayAr $savedTaskNoteAr".trim(),
                "$sprayEn $savedTaskNoteEn".trim(),
                listOf(AgroGlossary.PHI, AgroGlossary.ACTIVE_INGREDIENT)
            )
        )
    }

    private fun operations(cropId: String, month: Int): Triple<String, String, List<String>> = when (cropId.lowercase()) {
        "banana" -> if (month in setOf(12, 1, 2)) {
            Triple(
                "افحص أثر البرد، ونظّف الأجزاء الجافة بأمان. لا تزل خلفات أو أوراقاً خضراء إلا حسب نظام المزرعة وإرشاد المنطقة.",
                "Check for cold damage and safely clear dead material. Remove suckers or green leaves only under the farm's system and local advice.",
                listOf(AgroGlossary.WINTER_SERVICE, AgroGlossary.SUCKER_THINNING)
            )
        } else {
            Triple(
                "تابع الخلفات والحشائش، واسند السوباطة عند الحاجة. لا تكيّس إلا بعد ظهورها وبحسب السوق وطريقة الخدمة.",
                "Monitor suckers and weeds, and support a bunch if needed. Bag only after it appears and according to local practice.",
                listOf(AgroGlossary.SUCKER_THINNING, AgroGlossary.BAGGING)
            )
        }
        "mango" -> when (month) {
            in 2..5 -> Triple(
                "راقب ظهور النورات والعقد وحركة النمو؛ تجنب إزعاج الأزهار، وأزل فقط الأفرع المكسورة أو الميتة.",
                "Watch for flowering, fruit set, and new growth; avoid disturbing flowers and remove only broken or dead branches.",
                listOf(AgroGlossary.FLOWERING, AgroGlossary.FRUIT_SET, AgroGlossary.PRUNING)
            )
            in 6..9 -> Triple(
                "تابع حمل الثمار وسلامة الأفرع والتظليل والتهوية؛ اربط الأفرع المحملة إذا احتاجت دعماً.",
                "Monitor fruit load, branch safety, shade, and airflow; support loaded branches if needed.",
                listOf(AgroGlossary.PRUNING, AgroGlossary.FRUIT_SET)
            )
            else -> Triple(
                "نظّف الحشائش والمخلفات المريضة، وافحص الأفرع؛ التوقيت الدقيق للتقليم يتبع حالة الشجرة والإرشاد المحلي.",
                "Clear weeds and diseased debris and inspect branches; pruning timing depends on tree condition and local advice.",
                listOf(AgroGlossary.PRUNING)
            )
        }
        "orange", "mandarin", "lemon" -> Triple(
            if (month in 10..12 || month in 1..3) "افحص الثمار والنمو الجديد، ونظّف الحشائش والمخلفات من حول الشجرة." else "تابع نمو الثمار والأفرع، وحافظ على نظافة الحوض والصرف.",
            if (month in 10..12 || month in 1..3) "Inspect fruit and new growth and clear weeds and debris around the tree." else "Monitor fruit and branches and keep the basin and drainage clear.",
            listOf(AgroGlossary.WINTER_SERVICE)
        )
        else -> Triple(
            "افحص مرحلة نمو المحصول، وأزل الحشائش والمخلفات، وحافظ على الصرف. العملية الخاصة بالصنف تحتاج إرشاداً محلياً موثقاً.",
            "Check the crop stage, remove weeds and debris, and keep drainage clear. Cultivar-specific operations need verified local advice.",
            listOf(AgroGlossary.WINTER_SERVICE)
        )
    }
}

@Composable
fun MonthlyCarePanel(
    cropId: String,
    month: Int,
    arabic: Boolean,
    savedTasks: List<String>,
    salinitySeverity: String,
    salinityConcern: String,
    modifier: Modifier = Modifier
) {
    val categories = remember(cropId, month, savedTasks, salinitySeverity, salinityConcern) {
        MonthlyCarePlanLogic.categories(cropId, month, savedTasks, salinitySeverity, salinityConcern)
    }
    val expanded = remember(cropId, month) { mutableStateMapOf<String, Boolean>() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        categories.forEach { category ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (arabic) category.titleAr else category.titleEn,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        AgroGlossaryInfo(category.glossaryTerms)
                        TextButton(
                            onClick = { expanded[category.id] = expanded[category.id] != true }
                        ) { Text(if (expanded[category.id] == true) "−" else "+") }
                    }
                    if (expanded[category.id] == true) {
                        Text(
                            if (arabic) category.bodyAr else category.bodyEn,
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
