package com.agroplan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlin.math.max

@Composable
fun PlantingWizardDialog(
    cropId: String,
    cropName: String,
    initial: PlantingWizardState,
    location: FarmLocation?,
    arabic: Boolean,
    onDraftChanged: (PlantingWizardState) -> Unit,
    onCustomVarietyAdded: (String) -> Unit,
    onFinish: (PlantingWizardState) -> Unit,
    onDismiss: () -> Unit
) {
    var state by remember(cropId, initial) { mutableStateOf(initial) }
    var newVariety by remember { mutableStateOf("") }
    var showVarietyPicker by remember { mutableStateOf(false) }
    var monthMenuExpanded by remember { mutableStateOf(false) }
    var showAlternatives by remember { mutableStateOf(false) }
    fun tr(ar: String, en: String) = if (arabic) ar else en
    val steps = if (arabic) listOf(
        "المساحة", "التربة", "الصرف", "الملوحة", "مياه الري", "ميعاد الزراعة والأصناف", "ملاءمة الأرض"
    ) else listOf("Area", "Soil", "Drainage", "Salinity", "Irrigation water", "Planting month and varieties", "Plot suitability")
    val descriptions = if (arabic) listOf(
        "سجّل مساحة هذا المحصول في الأرض الحالية.",
        "اختَر وصفاً تقريبياً للتربة أو «غير معروف»؛ لا يُعد هذا تحليلاً للتربة.",
        "سجّل تقييمك الميداني للصرف قبل اعتماد أي توصية.",
        "اختَر الحالة الصحيحة. للموز والمانجو يلزم تحليل مياه وتربة؛ أو انتظر النتيجة قبل المتابعة.",
        "اختر مصدر المياه المستخدم فعلياً في هذه الأرض.",
        "اختَر شهراً وصنفاً من القائمة. النوافذ استرشادية ومقسّم المساحة لا يحدد عدد الشتلات.",
        "راجع أسباب التقييم والخطوات المقترحة قبل بدء الخطة السنوية."
    ) else listOf(
        "Record the area allocated to this crop in the current plot.",
        "Choose an approximate soil description or Unknown; this is not a soil test.",
        "Record your field drainage assessment before using any recommendation.",
        "Choose the right status. Banana and mango need soil and water tests, or wait for results.",
        "Choose the water source actually used on this plot.",
        "Choose a month and varieties. Windows are guidance; area splitting does not estimate plant count.",
        "Review the reasons and suggested actions before starting the annual plan."
    )

    fun change(next: PlantingWizardState) {
        val adjusted = if (next.areaFeddan != state.areaFeddan && next.areaFeddan != null &&
            next.areaFeddan > 0 && next.varieties.isNotEmpty()
        ) next.copy(varietyAreas = PlantingWizardLogic.allocateArea(next.areaFeddan, next.varieties.size))
        else next
        state = adjusted
        onDraftChanged(adjusted)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("مرشد زراعة $cropName", "Planting guide: $cropName"), fontWeight = FontWeight.Bold)
                LinearProgressIndicator(
                    progress = { (state.step + 1).toFloat() / PlantingWizardLogic.STEP_COUNT },
                    modifier = Modifier.fillMaxWidth().height(5.dp)
                )
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        tr(
                            "الخطوة ${state.step + 1} من ${PlantingWizardLogic.STEP_COUNT}: ${steps[state.step]}",
                            "Step ${state.step + 1} of ${PlantingWizardLogic.STEP_COUNT}: ${steps[state.step]}"
                        ),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge
                    )
                    val term = when (state.step) {
                        1 -> AgroGlossary.GENERAL
                        2 -> AgroGlossary.DRAINAGE
                        3 -> AgroGlossary.SALINITY
                        4 -> AgroGlossary.IRRIGATION
                        5 -> AgroGlossary.PLANTING_MONTH
                        else -> AgroGlossary.GENERAL
                    }
                    AgroGlossaryInfo(term)
                }
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().height(410.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PlantingStepDiagram(state.step)
                Text(descriptions[state.step], style = MaterialTheme.typography.bodySmall)
                when (state.step) {
                    0 -> OutlinedTextField(
                        value = state.areaFeddan?.toString().orEmpty(),
                        onValueChange = { value ->
                            val numeric = value.replace(',', '.').filter { it.isDigit() || it == '.' }
                            change(state.copy(areaFeddan = numeric.toDoubleOrNull()?.takeIf { it > 0.0 }))
                        },
                        label = { Text(tr("المساحة بالفدان", "Area in feddans")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    1 -> ChoiceRow(
                        choices = listOf("clay" to ("طينية" to "Clay"), "sandy" to ("رملية" to "Sandy"), "mixed" to ("مختلطة" to "Mixed"), "unknown" to ("غير معروف" to "Unknown")),
                        selected = state.soilType,
                        arabic = arabic,
                        onSelect = { change(state.copy(soilType = it, suitabilityOverrideConfirmed = false)) }
                    )
                    2 -> ChoiceRow(
                        choices = listOf("good" to ("جيد" to "Good"), "average" to ("متوسط" to "Average"), "poor" to ("ضعيف" to "Poor"), "unknown" to ("غير معروف" to "Unknown")),
                        selected = state.drainage,
                        arabic = arabic,
                        onSelect = { change(state.copy(drainage = it, suitabilityOverrideConfirmed = false)) }
                    )
                    3 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            tr("اختَر حالة الملوحة؛ غير معروف معناها مفيش تحليل، مش إن الملوحة صفر.", "Choose a salinity status. Unknown means untested, not zero salinity."),
                            style = MaterialTheme.typography.bodySmall
                        )
                        ChoiceRow(
                            choices = listOf(
                                "unknown" to ("غير معروف / لا يوجد تحليل" to "Unknown / not tested"),
                                "suspected" to ("اشتباه ملوحة" to "Suspected salinity"),
                                "no_visible_signs" to ("لا توجد علامات ظاهرة" to "No visible signs")
                            ),
                            selected = state.salinity.ifBlank { "unknown" }.let {
                                if (it == "untested") "unknown" else it
                            },
                            arabic = arabic,
                            onSelect = { change(state.copy(salinity = it, salinityResponsibilityConfirmed = false)) }
                        )
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(tr("نتيجة معمل (اختياري)", "Lab result (optional)"), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            AgroGlossaryInfo(AgroGlossary.EC)
                        }
                        OutlinedTextField(
                            value = state.salinityEc,
                            onValueChange = { change(state.copy(salinityEc = numericInput(it), suitabilityOverrideConfirmed = false)) },
                            label = { Text("EC") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.salinityTds,
                            onValueChange = { change(state.copy(salinityTds = numericInput(it), suitabilityOverrideConfirmed = false)) },
                            label = { Text("TDS") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = state.salinityPh,
                            onValueChange = { change(state.copy(salinityPh = numericInput(it), suitabilityOverrideConfirmed = false)) },
                            label = { Text("pH") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(tr("نتيجة المعمل بالنسبة للمحصول:", "Lab interpretation for this crop:"), fontWeight = FontWeight.SemiBold)
                        ChoiceRow(
                            choices = listOf(
                                "unknown" to ("غير محدد من المعمل" to "Not classified"),
                                "moderate" to ("ملوحة متوسطة" to "Moderate"),
                                "high" to ("ملوحة عالية" to "High")
                            ),
                            selected = state.salinitySeverity,
                            arabic = arabic,
                            onSelect = { change(state.copy(salinitySeverity = it, suitabilityOverrideConfirmed = false)) }
                        )
                        OutlinedButton(
                            onClick = {
                                change(state.copy(regionalEstimate = "unavailable", suitabilityOverrideConfirmed = false))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(tr("تقدير الملوحة حسب موقع الأرض على الخريطة", "Estimate salinity from plot location"))
                        }
                        if (state.regionalEstimate != "not_requested") {
                            val estimate = RegionalSalinityEstimator.estimate(location)
                            Text(
                                "${estimate.regionLabel}: ${if (arabic) estimate.messageAr else estimate.messageEn}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (PlantingGuidanceLogic.requiresLabTest(cropId)) {
                            Text(
                                tr(
                                    "الموز والمانجو حساسان للملوحة. التحليل المطلوب: تحليل ملوحة المياه والتربة: EC / TDS + pH. تقدر تنتظر النتيجة أو تتابع على مسؤوليتك.",
                                    "Banana and mango are salt-sensitive. Test soil and irrigation water for EC / TDS + pH. You can wait for results or proceed at your own responsibility."
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(
                                    checked = state.salinityResponsibilityConfirmed,
                                    onCheckedChange = {
                                        change(state.copy(salinityResponsibilityConfirmed = it))
                                    }
                                )
                                Text(
                                    tr("هتابع من غير تحليل على مسؤوليتي", "Proceed without a lab test at my own responsibility"),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        } else {
                            Text(
                                tr("لا يوجد بوابة تحليل إلزامية لهذا المحصول، لكن التحليل مفيد خصوصاً مع مياه البئر أو الخلط.", "No mandatory lab gate is set for this crop, but testing is useful, especially for well or mixed water."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    4 -> ChoiceRow(
                        choices = listOf("nile" to ("مياه النيل" to "Nile water"), "well" to ("بئر" to "Well"), "mixed" to ("مختلط" to "Mixed"), "unknown" to ("غير معروف" to "Unknown")),
                        selected = state.waterSource,
                        arabic = arabic,
                        onSelect = { change(state.copy(waterSource = it, suitabilityOverrideConfirmed = false)) }
                    )
                    5 -> {
                        val window = PlantingMonthCatalog.forCrop(cropId)
                        Box {
                            OutlinedButton(
                                onClick = { monthMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    state.plantingMonth?.let { PlantingMonthCatalog.monthName(it, arabic) }
                                        ?: tr("اختَر شهر الزراعة", "Choose planting month")
                                )
                            }
                            DropdownMenu(
                                expanded = monthMenuExpanded,
                                onDismissRequest = { monthMenuExpanded = false }
                            ) {
                                (1..12).forEach { month ->
                                    val status = window?.status(month) ?: PlantingMonthStatus.UNKNOWN
                                    val statusLabel = when (status) {
                                        PlantingMonthStatus.OPTIMAL -> tr("أفضل نافذة", "Optimal")
                                        PlantingMonthStatus.ACCEPTABLE -> tr("مقبول", "Acceptable")
                                        PlantingMonthStatus.OUT_OF_SEASON -> tr("خارج النافذة", "Out of season")
                                        PlantingMonthStatus.UNKNOWN -> tr("غير موثق", "Not listed")
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text("${PlantingMonthCatalog.monthName(month, arabic)} — $statusLabel")
                                        },
                                        onClick = {
                                            change(
                                                state.copy(
                                                    plantingMonth = month,
                                                    plantingDate = PlantingMonthCatalog.monthName(month, arabic),
                                                    suitabilityOverrideConfirmed = false
                                                )
                                            )
                                            monthMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        if (window != null) {
                            Text(window.noteAr.takeIf { arabic } ?: window.noteEn, style = MaterialTheme.typography.labelSmall)
                            Text(
                                tr("المصدر: ${window.sourceLabel}", "Source: ${window.sourceLabel}"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                tr("لا توجد نافذة زراعة موثقة لهذا المحصول في المكتبة؛ راجع مديرية الزراعة أو المشتل.", "No verified planting window is bundled for this crop; check the extension office or nursery."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        state.plantingMonth?.let { month ->
                            if (window?.status(month) == PlantingMonthStatus.OUT_OF_SEASON) {
                                Text(
                                    tr("تنبيه: الشهر خارج النافذة الاسترشادية؛ لا تتابع إلا بعد مراجعة مختص.", "Warning: this month is outside the guidance window; confirm with a specialist before proceeding."),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showVarietyPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (state.varieties.isEmpty()) tr("اختيار صنف أو أكثر", "Choose one or more varieties")
                                else tr("الأصناف المختارة: ${state.varieties.size}", "Selected varieties: ${state.varieties.size}")
                            )
                        }
                        if (state.varieties.isNotEmpty()) {
                            Text(tr("قسّم المساحة بين الأصناف:", "Split area between varieties:"), fontWeight = FontWeight.SemiBold)
                            state.varieties.forEachIndexed { index, variety ->
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${displayVarietyName(cropId, variety, arabic)} — ${"%.2f".format(java.util.Locale.US, state.varietyAreas.getOrNull(index) ?: 0.0)} ${tr("فدان", "feddan")}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val total = state.areaFeddan ?: 0.0
                                    val currentArea = state.varietyAreas.getOrNull(index) ?: 0.0
                                    val share = if (total > 0.0) (currentArea / total).toFloat() else 0.5f
                                    val maximum = (1.0 - 0.01 * (state.varieties.size - 1)).toFloat().coerceAtLeast(0.01f)
                                    Slider(
                                        value = share.coerceIn(0.01f, maximum),
                                        onValueChange = { value ->
                                            if (total > 0.0 && state.varietyAreas.size == state.varieties.size) {
                                                val areas = PlantingWizardLogic.adjustAreaShare(total, state.varietyAreas, index, value)
                                                change(state.copy(varietyAreas = areas))
                                            }
                                        },
                                        valueRange = 0.01f..maximum
                                    )
                                }
                            }
                            Text(
                                tr(
                                    "الإجمالي: ${"%.2f".format(state.varietyAreas.sum())} / ${"%.2f".format(state.areaFeddan ?: 0.0)} فدان",
                                    "Total: ${"%.2f".format(state.varietyAreas.sum())} / ${"%.2f".format(state.areaFeddan ?: 0.0)} feddan"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (PlantingWizardLogic.canAdvance(state, cropId)) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                            Text(
                                tr("المساحة محسوبة فقط؛ لا تقدّر عدد الشتلات من غير مسافات موثقة للصنف والأصل.", "Area split is arithmetic only; do not estimate plant count without verified cultivar and rootstock spacing."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        state.customVarietyNotes.forEach { (variety, note) ->
                            Text(
                                tr("ملاحظة AI غير موثقة لصنف $variety: $note", "Unverified AI note for $variety: $note"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    6 -> SuitabilityVerdictCard(
                        cropId = cropId,
                        state = state,
                        arabic = arabic,
                        showAlternatives = showAlternatives,
                        onEdit = { change(state.copy(step = 3, suitabilityOverrideConfirmed = false)) },
                        onShowAlternatives = { showAlternatives = !showAlternatives },
                        onOverrideChange = {
                            change(state.copy(suitabilityOverrideConfirmed = it))
                        }
                    )
                }
                Text(
                    tr("تُحفظ إجابات المرشد محلياً داخل ملف هذه الأرض فقط.", "Wizard answers are stored locally for this plot only."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            if (state.step < steps.lastIndex) {
                Button(
                    enabled = PlantingWizardLogic.canAdvance(state, cropId),
                    onClick = {
                        val nextStep = state.step + 1
                        change(state.copy(step = nextStep, progress = state.progress + state.step))
                    }
                ) {                 Text(tr("التالي", "Next")) }
            } else {
                Button(
                    enabled = PlantingWizardLogic.canAdvance(state, cropId),
                    onClick = { onFinish(state.copy(progress = state.progress + state.step)) }
                ) {                 Text(tr("حفظ الخطة", "Save plan")) }
            }
        },
        dismissButton = {
            Row {
                if (state.step > 0) {
                    TextButton(onClick = { change(state.copy(step = max(0, state.step - 1))) }) {
                        Text(tr("السابق", "Back"))
                    }
                }
                TextButton(onClick = onDismiss) { Text(tr("إغلاق", "Close")) }
            }
        },
        shape = RoundedCornerShape(24.dp)
    )
    if (showVarietyPicker) {
        val options = PlantingVarietyCatalog.forCrop(cropId)
        AlertDialog(
            onDismissRequest = { showVarietyPicker = false },
            title = {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        tr("اختَر صنفاً أو أكثر", "Choose one or more varieties"),
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.Bold
                    )
                    AgroGlossaryInfo(AgroGlossary.VARIETY)
                }
            },
            text = {
                Column(
                    Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        tr(
                            "الأسماء للتعرّف عليها فقط؛ تأكد من هوية الصنف والشتلة وملاءمتها لأرضك من المشتل.",
                            "Names are for orientation only; confirm cultivar identity, plant health, and site fit with the nursery."
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (options.isEmpty()) {
                        Text(
                            tr("لا توجد أصناف موثقة في المكتبة لهذا المحصول؛ أضف الاسم الذي تعرفه يدوياً.", "No sourced varieties are listed for this crop; add your own name below."),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    options.forEach { option ->
                        val key = option.nameEn
                        val selected = key in state.varieties
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val varieties = if (selected) state.varieties - key else state.varieties + key
                                    val areas = state.areaFeddan?.takeIf { it > 0.0 && varieties.isNotEmpty() }
                                        ?.let { PlantingWizardLogic.allocateArea(it, varieties.size) }.orEmpty()
                                    change(state.copy(varieties = varieties, varietyAreas = areas))
                                },
                                label = { Text(if (arabic) option.nameAr else option.nameEn) }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                (if (arabic) option.tagsAr else option.tagsEn).forEach { tag ->
                                    AssistChip(onClick = {}, label = { Text(tag, style = MaterialTheme.typography.labelSmall) })
                                }
                            }
                            Text(
                                if (arabic) option.reasonAr else option.reasonEn,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (option.sourceUrl.isNotBlank()) {
                                Text(
                                    tr("المصدر: ${option.sourceLabel}", "Source: ${option.sourceLabel}"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }
                    Text(tr("صنف آخر — إضافة يدوية", "Other variety — add manually"), fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newVariety,
                            onValueChange = { newVariety = it.take(80) },
                            label = { Text(tr("اسم الصنف", "Variety name")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = newVariety.isNotBlank() && state.varieties.size < 20,
                            onClick = {
                                val name = newVariety.trim()
                                val updated = PlantingWizardLogic.addVariety(state, name)
                                if (updated.varieties.size > state.varieties.size) {
                                    change(updated)
                                    onCustomVarietyAdded(name)
                                    newVariety = ""
                                }
                            }
                        ) { Text(tr("إضافة", "Add")) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVarietyPicker = false }) {
                    Text(tr("تم", "Done"))
                }
            }
        )
    }
}

@Composable
private fun SuitabilityVerdictCard(
    cropId: String,
    state: PlantingWizardState,
    arabic: Boolean,
    showAlternatives: Boolean,
    onEdit: () -> Unit,
    onShowAlternatives: () -> Unit,
    onOverrideChange: (Boolean) -> Unit
) {
    val result = PlantingGuidanceLogic.evaluate(cropId, state)
    val color = when (result.status) {
        SuitabilityStatus.SUITABLE -> MaterialTheme.colorScheme.primary
        SuitabilityStatus.CONDITIONALLY_SUITABLE -> MaterialTheme.colorScheme.tertiary
        SuitabilityStatus.NOT_SUITABLE -> MaterialTheme.colorScheme.error
    }
    val label = when (result.status) {
        SuitabilityStatus.SUITABLE -> if (arabic) "✅ صالحة للزراعة" else "✅ Suitable"
        SuitabilityStatus.CONDITIONALLY_SUITABLE -> if (arabic) "⚠️ صالحة بشروط / معالجات" else "⚠️ Conditionally suitable"
        SuitabilityStatus.NOT_SUITABLE -> if (arabic) "❌ غير صالحة حالياً" else "❌ Not suitable right now"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(if (arabic) "ليه؟" else "Why?", fontWeight = FontWeight.SemiBold)
                (if (arabic) result.reasonsAr else result.reasonsEn).forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall)
                }
                if (result.actionsAr.isNotEmpty()) {
                    Text(if (arabic) "اعمل إيه؟" else "What to do", fontWeight = FontWeight.SemiBold)
                    (if (arabic) result.actionsAr else result.actionsEn).forEach {
                        Text("• $it", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onEdit) {
                        Text(if (arabic) "تعديل البيانات / إعادة التحليل" else "Edit data / retest")
                    }
                    TextButton(onClick = onShowAlternatives) {
                        Text(if (arabic) "اقتراح بدائل" else "Alternative crops")
                    }
                }
                if (showAlternatives) {
                    Text(
                        if (arabic) "خيارات للنقاش مع مديرية الزراعة: الزيتون أو نخيل البلح قد يتحملان ظروفاً مختلفة، لكن ملاءمتهما لأرضك لا تُحسم من غير تحليل الملوحة والصرف والمياه."
                        else "Discuss olive or date palm with your local extension office; their fit for this plot cannot be decided without salinity, drainage, and water tests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (result.status != SuitabilityStatus.SUITABLE) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = state.suitabilityOverrideConfirmed, onCheckedChange = onOverrideChange)
                        Text(
                            if (arabic) "المتابعة على مسؤوليتي بعد مراجعة المخاطر" else "Proceed at my own responsibility after reviewing the risks",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Text(
                    if (arabic) "النتيجة إرشادية وليست ضماناً للنجاح؛ لا يُطبّق تعديل على خطة محفوظة تلقائياً."
                    else "This is guidance, not a guarantee. No saved plan is changed automatically.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

internal fun displayVarietyName(cropId: String, storedName: String, arabic: Boolean): String {
    val option = PlantingVarietyCatalog.forCrop(cropId).firstOrNull {
        it.nameEn.equals(storedName, ignoreCase = true) || it.nameAr.equals(storedName, ignoreCase = true)
    } ?: return storedName
    return if (arabic) option.nameAr else option.nameEn
}

private fun numericInput(value: String): String =
    value.replace(',', '.').filter { it.isDigit() || it == '.' }.take(16)

@Composable
private fun ChoiceRow(
    choices: List<Pair<String, Pair<String, String>>>,
    selected: String,
    arabic: Boolean,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (key, labels) ->
                    FilterChip(
                        selected = selected == key,
                        onClick = { onSelect(key) },
                        label = { Text(if (arabic) labels.first else labels.second, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlantingStepDiagram(step: Int) {
    val color = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.fillMaxWidth().height(94.dp)) {
        val centerX = size.width / 2
        val groundY = size.height * 0.72f
        drawLine(color.copy(alpha = 0.45f), Offset(12f, groundY), Offset(size.width - 12f, groundY), 3f)
        when (step) {
            0 -> {
                drawRect(color.copy(alpha = 0.18f), Offset(centerX - 66f, 20f), androidx.compose.ui.geometry.Size(132f, 38f))
                drawRect(color, Offset(centerX - 66f, 20f), androidx.compose.ui.geometry.Size(132f, 38f), style = Stroke(3f))
                drawLine(secondary, Offset(centerX - 48f, 39f), Offset(centerX + 48f, 39f), 3f, cap = StrokeCap.Round)
            }
            1, 2, 3 -> {
                drawLine(secondary, Offset(centerX, groundY), Offset(centerX, 24f), 5f, cap = StrokeCap.Round)
                drawCircle(color, 26f, Offset(centerX, 28f), style = Stroke(3f))
                drawLine(color, Offset(centerX - 50f, groundY + 8f), Offset(centerX + 50f, groundY + 8f), 3f)
                if (step == 2) {
                    drawLine(secondary, Offset(centerX - 75f, groundY + 14f), Offset(centerX - 35f, groundY + 14f), 3f)
                    drawLine(secondary, Offset(centerX + 35f, groundY + 14f), Offset(centerX + 75f, groundY + 14f), 3f)
                }
            }
            else -> {
                drawCircle(color, 10f, Offset(centerX - 50f, 40f))
                drawCircle(secondary, 10f, Offset(centerX, 40f))
                drawCircle(color, 10f, Offset(centerX + 50f, 40f))
                drawLine(secondary, Offset(centerX - 50f, 40f), Offset(centerX + 50f, 40f), 2f)
            }
        }
    }
}
