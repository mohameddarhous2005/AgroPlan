package com.agroplan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
    cropName: String,
    initial: PlantingWizardState,
    arabic: Boolean,
    onDraftChanged: (PlantingWizardState) -> Unit,
    onFinish: (PlantingWizardState) -> Unit,
    onDismiss: () -> Unit
) {
    var state by remember(cropName) { mutableStateOf(initial) }
    var newVariety by remember { mutableStateOf("") }
    fun tr(ar: String, en: String) = if (arabic) ar else en
    val steps = if (arabic) listOf(
        "المساحة", "التربة", "الصرف", "الملوحة", "مياه الري", "موعد الزراعة والأصناف"
    ) else listOf("Area", "Soil", "Drainage", "Salinity", "Irrigation water", "Planting date and varieties")
    val descriptions = if (arabic) listOf(
        "سجّل مساحة هذا المحصول في الأرض الحالية.",
        "اختَر وصفاً تقريبياً للتربة أو «غير معروف»؛ لا يُعد هذا تحليلاً للتربة.",
        "سجّل تقييمك الميداني للصرف قبل اعتماد أي توصية.",
        "إذا لم يتوفر تحليل، اختَر «غير معروف» ولا تفترض مستوى الملوحة.",
        "اختر مصدر المياه المستخدم فعلياً في هذه الأرض.",
        "أدخل الموعد والأصناف التي اخترتها. تقسيم المساحة حسابي فقط وليس توصية كثافة."
    ) else listOf(
        "Record the area allocated to this crop in the current plot.",
        "Choose an approximate soil description or Unknown; this is not a soil test.",
        "Record your field drainage assessment before using any recommendation.",
        "If there is no soil test, choose Unknown and do not assume salinity.",
        "Choose the water source actually used on this plot.",
        "Enter the planting date and chosen varieties. Area splitting is arithmetic, not a density recommendation."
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
                Text(
                    tr(
                        "الخطوة ${state.step + 1} من ${PlantingWizardLogic.STEP_COUNT}: ${steps[state.step]}",
                        "Step ${state.step + 1} of ${PlantingWizardLogic.STEP_COUNT}: ${steps[state.step]}"
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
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
                        onSelect = { change(state.copy(soilType = it)) }
                    )
                    2 -> ChoiceRow(
                        choices = listOf("good" to ("جيد" to "Good"), "average" to ("متوسط" to "Average"), "poor" to ("ضعيف" to "Poor"), "unknown" to ("غير معروف" to "Unknown")),
                        selected = state.drainage,
                        arabic = arabic,
                        onSelect = { change(state.copy(drainage = it)) }
                    )
                    3 -> ChoiceRow(
                        choices = listOf("untested" to ("لا يوجد تحليل" to "Not tested"), "suspected" to ("اشتباه ملوحة" to "Suspected salinity"), "no_visible_signs" to ("لا توجد علامات ظاهرة" to "No visible signs")),
                        selected = state.salinity,
                        arabic = arabic,
                        onSelect = { change(state.copy(salinity = it)) }
                    )
                    4 -> ChoiceRow(
                        choices = listOf("nile" to ("مياه النيل" to "Nile water"), "well" to ("بئر" to "Well"), "mixed" to ("مختلط" to "Mixed"), "unknown" to ("غير معروف" to "Unknown")),
                        selected = state.waterSource,
                        arabic = arabic,
                        onSelect = { change(state.copy(waterSource = it)) }
                    )
                    5 -> {
                        OutlinedTextField(
                            value = state.plantingDate,
                            onValueChange = { change(state.copy(plantingDate = it.take(40))) },
                            label = { Text(tr("موعد الزراعة (مثال: نوفمبر 2026)", "Planting date (e.g., November 2026)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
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
                                    val varieties = (state.varieties + newVariety.trim()).distinct()
                                    val areas = state.areaFeddan?.let {
                                        PlantingWizardLogic.allocateArea(it, varieties.size)
                                    }.orEmpty()
                                    change(state.copy(varieties = varieties, varietyAreas = areas))
                                    newVariety = ""
                                }
                            ) { Text(tr("إضافة", "Add")) }
                        }
                        if (state.varieties.isNotEmpty()) {
                            Text(tr("توزيع حسابي متساوٍ للمساحة:", "Equal arithmetic area allocation:"), fontWeight = FontWeight.SemiBold)
                            state.varieties.forEachIndexed { index, variety ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        variety,
                                        modifier = Modifier.weight(1f).padding(top = 18.dp),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    OutlinedTextField(
                                        value = state.varietyAreas.getOrNull(index)?.toString().orEmpty(),
                                        onValueChange = { raw ->
                                            val number = raw.replace(',', '.').filter { it.isDigit() || it == '.' }
                                            val values = state.varietyAreas.toMutableList()
                                            while (values.size < state.varieties.size) {
                                                values.add(0.0)
                                            }
                                            values[index] = number.toDoubleOrNull() ?: 0.0
                                            change(state.copy(varietyAreas = values))
                                        },
                                        label = { Text(tr("فدان", "feddan")) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(0.8f)
                                    )
                                    TextButton(onClick = {
                                        val varieties = state.varieties.toMutableList().also { it.removeAt(index) }
                                        val areas = if (varieties.isEmpty()) emptyList()
                                        else state.areaFeddan?.let { PlantingWizardLogic.allocateArea(it, varieties.size) }.orEmpty()
                                        change(state.copy(varieties = varieties, varietyAreas = areas))
                                    }) { Text("×") }
                                }
                            }
                            Text(
                                tr(
                                    "الإجمالي: ${"%.2f".format(state.varietyAreas.sum())} / ${"%.2f".format(state.areaFeddan ?: 0.0)} فدان",
                                    "Total: ${"%.2f".format(state.varietyAreas.sum())} / ${"%.2f".format(state.areaFeddan ?: 0.0)} feddan"
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (PlantingWizardLogic.canAdvance(state)) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.error
                            )
                            Text(
                                tr(
                                    "المساحة محسوبة فقط؛ لا تُقدّر عدد الشتلات قبل مصدر رسمي موثّق للمسافات.",
                                    "Only area is calculated; seedling counts require a verified official spacing source."
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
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
                    enabled = PlantingWizardLogic.canAdvance(state),
                    onClick = {
                        val nextStep = state.step + 1
                        change(state.copy(step = nextStep, progress = state.progress + state.step))
                    }
                ) {                 Text(tr("التالي", "Next")) }
            } else {
                Button(
                    enabled = PlantingWizardLogic.canAdvance(state),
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
}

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
                drawLine(color, Offset(centerX - 50f, 60f), Offset(centerX - 50f, groundY), 2f)
                drawLine(color, Offset(centerX, 60f), Offset(centerX, groundY), 2f)
                drawLine(color, Offset(centerX + 50f, 60f), Offset(centerX + 50f, groundY), 2f)
            }
        }
    }
}
