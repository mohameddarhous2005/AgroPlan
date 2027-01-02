package com.agroplan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

object AgroGlossary {
    const val GENERAL = "general"
    const val DRAINAGE = "drainage"
    const val SALINITY = "salinity"
    const val EC = "ec"
    const val TDS = "tds"
    const val PH = "ph"
    const val PLANTING_MONTH = "planting_month"
    const val VARIETY = "variety"
    const val IRRIGATION = "irrigation"
    const val DRYING_OFF = "drying_off"
    const val FERTILIZATION = "fertilization"
    const val WINTER_SERVICE = "winter_service"
    const val PRUNING = "pruning"
    const val FLOWERING = "flowering"
    const val FRUIT_SET = "fruit_set"
    const val BAGGING = "bagging"
    const val SUCKER_THINNING = "sucker_thinning"
    const val PHI = "phi"
    const val LEACHING = "leaching"
    const val ACTIVE_INGREDIENT = "active_ingredient"

    data class ResourceIds(val title: Int, val explanation: Int, val fieldCheck: Int)
    data class Content(val title: String, val explanation: String, val fieldCheck: String)
    private data class BilingualIds(val arabic: ResourceIds, val english: ResourceIds)

    private val resources = mapOf(
        GENERAL to bilingual(R.string.glossary_general_title_ar, R.string.glossary_general_explanation_ar, R.string.glossary_general_check_ar, R.string.glossary_general_title_en, R.string.glossary_general_explanation_en, R.string.glossary_general_check_en),
        DRAINAGE to bilingual(R.string.glossary_drainage_title_ar, R.string.glossary_drainage_explanation_ar, R.string.glossary_drainage_check_ar, R.string.glossary_drainage_title_en, R.string.glossary_drainage_explanation_en, R.string.glossary_drainage_check_en),
        SALINITY to bilingual(R.string.glossary_salinity_title_ar, R.string.glossary_salinity_explanation_ar, R.string.glossary_salinity_check_ar, R.string.glossary_salinity_title_en, R.string.glossary_salinity_explanation_en, R.string.glossary_salinity_check_en),
        EC to bilingual(R.string.glossary_ec_title_ar, R.string.glossary_ec_explanation_ar, R.string.glossary_ec_check_ar, R.string.glossary_ec_title_en, R.string.glossary_ec_explanation_en, R.string.glossary_ec_check_en),
        TDS to bilingual(R.string.glossary_tds_title_ar, R.string.glossary_tds_explanation_ar, R.string.glossary_tds_check_ar, R.string.glossary_tds_title_en, R.string.glossary_tds_explanation_en, R.string.glossary_tds_check_en),
        PH to bilingual(R.string.glossary_ph_title_ar, R.string.glossary_ph_explanation_ar, R.string.glossary_ph_check_ar, R.string.glossary_ph_title_en, R.string.glossary_ph_explanation_en, R.string.glossary_ph_check_en),
        PLANTING_MONTH to bilingual(R.string.glossary_planting_month_title_ar, R.string.glossary_planting_month_explanation_ar, R.string.glossary_planting_month_check_ar, R.string.glossary_planting_month_title_en, R.string.glossary_planting_month_explanation_en, R.string.glossary_planting_month_check_en),
        VARIETY to bilingual(R.string.glossary_variety_title_ar, R.string.glossary_variety_explanation_ar, R.string.glossary_variety_check_ar, R.string.glossary_variety_title_en, R.string.glossary_variety_explanation_en, R.string.glossary_variety_check_en),
        IRRIGATION to bilingual(R.string.glossary_irrigation_title_ar, R.string.glossary_irrigation_explanation_ar, R.string.glossary_irrigation_check_ar, R.string.glossary_irrigation_title_en, R.string.glossary_irrigation_explanation_en, R.string.glossary_irrigation_check_en),
        DRYING_OFF to bilingual(R.string.glossary_drying_off_title_ar, R.string.glossary_drying_off_explanation_ar, R.string.glossary_drying_off_check_ar, R.string.glossary_drying_off_title_en, R.string.glossary_drying_off_explanation_en, R.string.glossary_drying_off_check_en),
        FERTILIZATION to bilingual(R.string.glossary_fertilization_title_ar, R.string.glossary_fertilization_explanation_ar, R.string.glossary_fertilization_check_ar, R.string.glossary_fertilization_title_en, R.string.glossary_fertilization_explanation_en, R.string.glossary_fertilization_check_en),
        WINTER_SERVICE to bilingual(R.string.glossary_winter_service_title_ar, R.string.glossary_winter_service_explanation_ar, R.string.glossary_winter_service_check_ar, R.string.glossary_winter_service_title_en, R.string.glossary_winter_service_explanation_en, R.string.glossary_winter_service_check_en),
        PRUNING to bilingual(R.string.glossary_pruning_title_ar, R.string.glossary_pruning_explanation_ar, R.string.glossary_pruning_check_ar, R.string.glossary_pruning_title_en, R.string.glossary_pruning_explanation_en, R.string.glossary_pruning_check_en),
        FLOWERING to bilingual(R.string.glossary_flowering_title_ar, R.string.glossary_flowering_explanation_ar, R.string.glossary_flowering_check_ar, R.string.glossary_flowering_title_en, R.string.glossary_flowering_explanation_en, R.string.glossary_flowering_check_en),
        FRUIT_SET to bilingual(R.string.glossary_fruit_set_title_ar, R.string.glossary_fruit_set_explanation_ar, R.string.glossary_fruit_set_check_ar, R.string.glossary_fruit_set_title_en, R.string.glossary_fruit_set_explanation_en, R.string.glossary_fruit_set_check_en),
        BAGGING to bilingual(R.string.glossary_bagging_title_ar, R.string.glossary_bagging_explanation_ar, R.string.glossary_bagging_check_ar, R.string.glossary_bagging_title_en, R.string.glossary_bagging_explanation_en, R.string.glossary_bagging_check_en),
        SUCKER_THINNING to bilingual(R.string.glossary_sucker_thinning_title_ar, R.string.glossary_sucker_thinning_explanation_ar, R.string.glossary_sucker_thinning_check_ar, R.string.glossary_sucker_thinning_title_en, R.string.glossary_sucker_thinning_explanation_en, R.string.glossary_sucker_thinning_check_en),
        PHI to bilingual(R.string.glossary_phi_title_ar, R.string.glossary_phi_explanation_ar, R.string.glossary_phi_check_ar, R.string.glossary_phi_title_en, R.string.glossary_phi_explanation_en, R.string.glossary_phi_check_en),
        LEACHING to bilingual(R.string.glossary_leaching_title_ar, R.string.glossary_leaching_explanation_ar, R.string.glossary_leaching_check_ar, R.string.glossary_leaching_title_en, R.string.glossary_leaching_explanation_en, R.string.glossary_leaching_check_en),
        ACTIVE_INGREDIENT to bilingual(R.string.glossary_active_ingredient_title_ar, R.string.glossary_active_ingredient_explanation_ar, R.string.glossary_active_ingredient_check_ar, R.string.glossary_active_ingredient_title_en, R.string.glossary_active_ingredient_explanation_en, R.string.glossary_active_ingredient_check_en)
    )

    private fun bilingual(
        titleAr: Int,
        explanationAr: Int,
        checkAr: Int,
        titleEn: Int,
        explanationEn: Int,
        checkEn: Int
    ) = BilingualIds(
        ResourceIds(titleAr, explanationAr, checkAr),
        ResourceIds(titleEn, explanationEn, checkEn)
    )

    fun resourceIds(term: String, languageTag: String): ResourceIds {
        val entry = resources[term] ?: resources.getValue(GENERAL)
        return if (languageTag.startsWith("en", ignoreCase = true)) entry.english else entry.arabic
    }

    fun resolve(term: String, languageTag: String, stringById: (Int) -> String): Content {
        val ids = resourceIds(term, languageTag)
        val title = stringById(ids.title)
        val explanation = stringById(ids.explanation)
        val fieldCheck = stringById(ids.fieldCheck)
        return Content(title, explanation, fieldCheck)
    }
}

@Composable
fun AgroGlossaryInfo(term: String, modifier: Modifier = Modifier) {
    AgroGlossaryInfo(listOf(term), modifier)
}

@Composable
fun AgroGlossaryInfo(terms: List<String>, modifier: Modifier = Modifier) {
    val uniqueTerms = remember(terms) {
        (terms.ifEmpty { listOf(AgroGlossary.GENERAL) }).distinct()
    }
    var open by remember(uniqueTerms) { mutableStateOf(false) }
    val language = LocalContext.current.lang()
    val english = language.startsWith("en", ignoreCase = true)
    val fieldCheckLabel = if (english) R.string.glossary_field_check_label_en else R.string.glossary_field_check_label_ar
    val closeLabel = if (english) R.string.glossary_close_en else R.string.glossary_close_ar
    IconButton(onClick = { open = true }, modifier = modifier) {
        Text("ℹ", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(if (english) "Field glossary" else "مصطلحات ميدانية", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    uniqueTerms.forEach { term ->
                        val ids = AgroGlossary.resourceIds(term, language)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(ids.title), fontWeight = FontWeight.SemiBold)
                            Text(stringResource(ids.explanation))
                            Row {
                                Text(
                                    stringResource(fieldCheckLabel),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                Text(stringResource(ids.fieldCheck))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) {
                    Text(stringResource(closeLabel))
                }
            }
        )
    }
}
