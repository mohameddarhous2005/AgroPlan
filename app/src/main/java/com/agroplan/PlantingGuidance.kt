package com.agroplan

enum class PlantingMonthStatus { OPTIMAL, ACCEPTABLE, OUT_OF_SEASON, UNKNOWN }

data class PlantingWindow(
    val optimalMonths: Set<Int>,
    val acceptableMonths: Set<Int>,
    val sourceLabel: String,
    val sourceUrl: String,
    val noteAr: String,
    val noteEn: String
) {
    fun status(month: Int): PlantingMonthStatus = when (month) {
        in optimalMonths -> PlantingMonthStatus.OPTIMAL
        in acceptableMonths -> PlantingMonthStatus.ACCEPTABLE
        else -> PlantingMonthStatus.OUT_OF_SEASON
    }
}

object PlantingMonthCatalog {
    private const val NURSERY_GUIDE = "دليل مشتل مصري — نافذة استرشادية غير معتمدة رسمياً"
    private const val NURSERY_URL =
        "https://mashtl-ahmed-3atya.com/%D9%85%D9%88%D8%B9%D8%AF-%D8%B2%D8%B1%D8%A7%D8%B9%D8%A9-%D8%B4%D8%AA%D9%84%D8%A7%D8%AA-%D8%A7%D9%84%D9%81%D8%A7%D9%83%D9%87%D8%A9-%D9%81%D9%8A-%D9%85%D8%B5%D8%B1/"

    private val windows = mapOf(
        "mango" to PlantingWindow(
            optimalMonths = setOf(10, 11, 12),
            acceptableMonths = setOf(1),
            sourceLabel = "دليل زراعة مصري غير رسمي — راجع الإرشاد المحلي",
            sourceUrl = "https://plantinegy.com/%D8%B2%D8%B1%D8%A7%D8%B9%D8%A9-%D8%A7%D9%84%D9%85%D8%A7%D9%86%D8%AC%D9%88-%D9%81%D9%8A-%D9%85%D8%B5%D8%B1",
            noteAr = "الموعد يتأثر بالصقيع والصنف ومكان الأرض؛ احمِ الشتلة الصغيرة وأكّد الموعد محلياً.",
            noteEn = "Timing depends on frost, cultivar, and location; protect young plants and confirm locally."
        ),
        "orange" to PlantingWindow(
            optimalMonths = setOf(2, 3, 4),
            acceptableMonths = setOf(5),
            sourceLabel = NURSERY_GUIDE,
            sourceUrl = NURSERY_URL,
            noteAr = "نافذة موالح عامة؛ تجنّب الحر الشديد والصقيع وأكّد الموعد مع المشتل المحلي.",
            noteEn = "A general citrus window; avoid heat and frost and confirm with a local nursery."
        ),
        "mandarin" to PlantingWindow(
            optimalMonths = setOf(2, 3, 4),
            acceptableMonths = setOf(5),
            sourceLabel = NURSERY_GUIDE,
            sourceUrl = NURSERY_URL,
            noteAr = "نافذة موالح عامة؛ تجنّب الحر الشديد والصقيع وأكّد الموعد مع المشتل المحلي.",
            noteEn = "A general citrus window; avoid heat and frost and confirm with a local nursery."
        ),
        "lemon" to PlantingWindow(
            optimalMonths = setOf(2, 3, 4),
            acceptableMonths = setOf(5),
            sourceLabel = NURSERY_GUIDE,
            sourceUrl = NURSERY_URL,
            noteAr = "نافذة موالح عامة؛ تجنّب الحر الشديد والصقيع وأكّد الموعد مع المشتل المحلي.",
            noteEn = "A general citrus window; avoid heat and frost and confirm with a local nursery."
        ),
        "banana" to PlantingWindow(
            optimalMonths = setOf(3, 4, 5),
            acceptableMonths = setOf(6, 7, 8, 9),
            sourceLabel = NURSERY_GUIDE,
            sourceUrl = NURSERY_URL,
            noteAr = "الدفء مهم للفسائل؛ النافذة عامة ولا تغني عن موعد المنطقة والصنف.",
            noteEn = "Warm soil matters for suckers; this broad window does not replace local cultivar advice."
        )
    )

    fun forCrop(cropId: String): PlantingWindow? = windows[cropId.lowercase()]

    fun parseLegacyMonth(value: String): Int? {
        val normalized = value.trim().lowercase()
            .map { char ->
                when (char) {
                    in '٠'..'٩' -> '0' + (char - '٠')
                    in '۰'..'۹' -> '0' + (char - '۰')
                    else -> char
                }
            }.joinToString("")
        normalized.toIntOrNull()?.takeIf { it in 1..12 }?.let { return it }
        Regex("""^\d{4}[-/](\d{1,2})(?:[-/]\d{1,2})?$""")
            .matchEntire(normalized)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 1..12 }
            ?.let { return it }
        val monthNames = listOf(
            listOf("يناير", "january", "jan"),
            listOf("فبراير", "february", "feb"),
            listOf("مارس", "march", "mar"),
            listOf("أبريل", "ابريل", "april", "apr"),
            listOf("مايو", "may"),
            listOf("يونيو", "june", "jun"),
            listOf("يوليو", "july", "jul"),
            listOf("أغسطس", "اغسطس", "august", "aug"),
            listOf("سبتمبر", "september", "sep"),
            listOf("أكتوبر", "اكتوبر", "october", "oct"),
            listOf("نوفمبر", "november", "nov"),
            listOf("ديسمبر", "december", "dec")
        )
        return monthNames.indexOfFirst { aliases -> normalized in aliases }
            .takeIf { it >= 0 }
            ?.plus(1)
    }

    fun monthName(month: Int, arabic: Boolean): String {
        require(month in 1..12)
        val arabicMonths = listOf(
            "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
            "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
        )
        val englishMonths = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        return (if (arabic) arabicMonths else englishMonths)[month - 1]
    }
}

data class VarietyOption(
    val nameAr: String,
    val nameEn: String,
    val tagsAr: List<String>,
    val tagsEn: List<String>,
    val reasonAr: String,
    val reasonEn: String,
    val sourceLabel: String,
    val sourceUrl: String
)

object PlantingVarietyCatalog {
    private fun option(
        ar: String,
        en: String,
        tagsAr: List<String>,
        tagsEn: List<String>,
        reasonAr: String,
        reasonEn: String,
        source: String,
        url: String
) = VarietyOption(ar, en, tagsAr, tagsEn, reasonAr, reasonEn, source, url)

    private val mangoSource = "مركز البحوث الزراعية — نشرة المانجو (راجع التوافق المحلي)"
    private const val MANGO_URL = "https://www.arc.sci.eg/SubIndex/Related/2116/Attachment.pdf"
    private const val BANANA_SOURCE =
        "دراسة أصناف موز في سوهاج؛ نتائجها لا تعمم على كل منطقة"
    private const val BANANA_URL =
        "https://www.researchgate.net/profile/Emadeldin-Ahmed/publication/340021153_Evaluation_of_Two_Banana_Cultivars_Produced_from_Meristem_Culture_in_Comparison_with_Traditional_Culture_of_Basrai_under_the_Conditions_of_Sohag_Governorate_Upper_Egypt/links/5e72c937a6fdcc37caf635d6/Evaluation-of-Two-Banana-Cultivars-Produced-from-Meristem-Culture-in-Comparison-with-Traditional-Culture-of-Basrai-under-the-Conditions-of-Sohag-Governorate-Upper-Egypt.pdf"
    private const val GENERAL_SOURCE =
        "أسماء للتعرّف عليها فقط؛ اطلب بطاقة الصنف من المشتل"

    private val catalogs = mapOf(
        "mango" to listOf(
            option("عويس", "Owais", listOf("متداول محلياً"), listOf("Known locally"), "اسأل عن مصدر الشتلة والأصل؛ الاسم وحده لا يضمن الملاءمة.", "Confirm the nursery source and rootstock; the name alone does not ensure suitability.", mangoSource, MANGO_URL),
            option("زبدية", "Zebda", listOf("متداول محلياً"), listOf("Known locally"), "اسأل عن مصدر الشتلة والأصل؛ الاسم وحده لا يضمن الملاءمة.", "Confirm the nursery source and rootstock; the name alone does not ensure suitability.", mangoSource, MANGO_URL),
            option("كيت", "Keitt", listOf("متداول محلياً"), listOf("Known locally"), "اسأل عن مصدر الشتلة والأصل؛ الاسم وحده لا يضمن الملاءمة.", "Confirm the nursery source and rootstock; the name alone does not ensure suitability.", mangoSource, MANGO_URL),
            option("نعومي", "Naomi", listOf("متداول محلياً"), listOf("Known locally"), "اسأل عن مصدر الشتلة والأصل؛ الاسم وحده لا يضمن الملاءمة.", "Confirm the nursery source and rootstock; the name alone does not ensure suitability.", GENERAL_SOURCE, "")
        ),
        "banana" to listOf(
            option("ويليامز", "Williams", listOf("دُرس في مصر"), listOf("Studied in Egypt"), "الدراسة المذكورة من سوهاج؛ طابقها مع منطقتك ومصدر الفسيلة.", "The cited study is from Sohag; confirm fit for your region and sucker source.", BANANA_SOURCE, BANANA_URL),
            option("جراند نين", "Grand Nain", listOf("دُرس في مصر"), listOf("Studied in Egypt"), "الدراسة المذكورة من سوهاج؛ طابقها مع منطقتك ومصدر الفسيلة.", "The cited study is from Sohag; confirm fit for your region and sucker source.", BANANA_SOURCE, BANANA_URL),
            option("بصراي", "Basrai", listOf("صنف محلي معروف"), listOf("Known local cultivar"), "اسأل عن مصدر الفسيلة وسلامتها؛ لا تعتمد على الاسم وحده.", "Confirm sucker identity and health; do not rely on the name alone.", BANANA_SOURCE, BANANA_URL),
            option("هندي", "Hindi", listOf("صنف محلي معروف"), listOf("Known local cultivar"), "اسأل عن مصدر الفسيلة وسلامتها؛ لا تعتمد على الاسم وحده.", "Confirm sucker identity and health; do not rely on the name alone.", BANANA_SOURCE, BANANA_URL)
        ),
        "orange" to listOf(
            option("أبو سرة", "Navel", listOf("اسأل عن موعد النضج"), listOf("Ask about maturity timing"), "اطلب بطاقة الصنف وموعد النضج المناسب للسوق المحلي.", "Ask for the cultivar label and local maturity timing.", GENERAL_SOURCE, ""),
            option("فالنسيا", "Valencia", listOf("اسأل عن موعد النضج"), listOf("Ask about maturity timing"), "اطلب بطاقة الصنف وموعد النضج المناسب للسوق المحلي.", "Ask for the cultivar label and local maturity timing.", GENERAL_SOURCE, ""),
            option("بلدي", "Baladi", listOf("اسم متداول"), listOf("Common name"), "تأكد من هوية الصنف؛ قد تختلف الأسماء بين المشاتل.", "Verify cultivar identity; names can vary between nurseries.", GENERAL_SOURCE, "")
        ),
        "mandarin" to listOf(
            option("يوسفي بلدي", "Baladi mandarin", listOf("اسم متداول"), listOf("Common name"), "تأكد من هوية الصنف وموعد نضجه في محافظتك.", "Verify cultivar identity and local maturity timing.", GENERAL_SOURCE, ""),
            option("كلمنتينا", "Clementine", listOf("اسأل عن موعد النضج"), listOf("Ask about maturity timing"), "اطلب بطاقة الصنف وتوافقه مع موقعك من المشتل.", "Ask the nursery for the cultivar label and site fit.", GENERAL_SOURCE, "")
        )
    )

    fun forCrop(cropId: String): List<VarietyOption> = catalogs[cropId.lowercase()].orEmpty()
}

data class RegionalSalinityEstimate(
    val regionLabel: String,
    val risk: String?,
    val messageAr: String,
    val messageEn: String,
    val sourceLabel: String
)

object RegionalSalinityEstimator {
    fun estimate(location: FarmLocation?): RegionalSalinityEstimate {
        val region = when {
            location == null -> "الموقع غير محدد"
            location.latitude !in 22.0..32.0 || location.longitude !in 24.0..37.0 -> "خارج نطاق مصر"
            location.latitude >= 29.0 -> "شمال مصر / الدلتا"
            else -> "وادي النيل أو جنوب مصر"
        }
        return RegionalSalinityEstimate(
            regionLabel = region,
            risk = null,
            messageAr = "لا توجد قاعدة موثقة تربط هذه الإحداثيات بملوحة مياه أو تربة هذه الأرض. التقدير الإقليمي غير متاح؛ اعتمد على تحليل عينة من أرضك ومصدر مياهك.",
            messageEn = "No verified dataset links these coordinates to this plot's soil or water salinity. A regional estimate is unavailable; test this plot and its water source.",
            sourceLabel = "لا توجد طبقة بيانات محلية موثوقة — لا يُعرض رقم تخميني"
        )
    }
}

enum class SuitabilityStatus { SUITABLE, CONDITIONALLY_SUITABLE, NOT_SUITABLE }

data class SuitabilityResult(
    val status: SuitabilityStatus,
    val reasonsAr: List<String>,
    val reasonsEn: List<String>,
    val actionsAr: List<String>,
    val actionsEn: List<String>
)

object PlantingGuidanceLogic {
    private val sensitiveCropIds = setOf("banana", "mango", "strawberry")
    private val unsafeAiAdvice = Regex(
        "(?i)(pesticide|insecticide|fungicide|herbicide|spray|dosage|dose|mix|active ingredient|PHI|مبيد|دواء|جرعة|خلط|مادة فعالة|فترة الأمان|رش)"
    )

    fun requiresLabTest(cropId: String): Boolean = cropId.lowercase() in sensitiveCropIds

    fun safeCustomVarietyNote(raw: String): String? {
        val clean = raw.trim().take(900)
        if (clean.isBlank() || unsafeAiAdvice.containsMatchIn(clean)) return null
        return clean
    }

    fun hasLabResult(state: PlantingWizardState): Boolean {
        val hasSalinityValue = state.salinityEc.toDoubleOrNull()?.isFinite() == true ||
            state.salinityTds.toDoubleOrNull()?.isFinite() == true
        val ph = state.salinityPh.toDoubleOrNull()
        return hasSalinityValue && ph != null && ph.isFinite() && ph in 0.0..14.0
    }

    fun evaluate(cropId: String, state: PlantingWizardState): SuitabilityResult {
        val reasonsAr = mutableListOf<String>()
        val reasonsEn = mutableListOf<String>()
        val actionsAr = mutableListOf<String>()
        val actionsEn = mutableListOf<String>()
        var status = SuitabilityStatus.SUITABLE

        fun condition(ar: String, en: String, actionAr: String, actionEn: String) {
            if (status == SuitabilityStatus.SUITABLE) {
                status = SuitabilityStatus.CONDITIONALLY_SUITABLE
            }
            reasonsAr += ar
            reasonsEn += en
            actionsAr += actionAr
            actionsEn += actionEn
        }

        fun blocker(ar: String, en: String, actionAr: String, actionEn: String) {
            status = SuitabilityStatus.NOT_SUITABLE
            reasonsAr += ar
            reasonsEn += en
            actionsAr += actionAr
            actionsEn += actionEn
        }

        if (state.salinitySeverity == "high") {
            blocker(
                "نتيجة التحليل سُجلت كملوحة عالية؛ لا تبدأ الزراعة قبل مراجعة المختبر والمهندس.",
                "The entered result is marked high salinity; do not plant before reviewing it with the lab and an agronomist.",
                "أعد تحليل عينة التربة والمياه واطلب تقييم المحصول والبدائل.",
                "Retest soil and water and ask an agronomist to assess this crop and alternatives."
            )
        } else if (state.salinitySeverity == "moderate" || state.salinity == "suspected") {
            condition(
                "هناك ملوحة متوسطة أو اشتباه مسجل؛ لا تكفي العلامات الظاهرة لتحديد المستوى.",
                "Moderate salinity or a suspected issue is recorded; visible signs alone cannot determine its level.",
                "راجع EC/TDS وpH للتربة ومياه الري، وتأكد من الصرف قبل أي غسيل.",
                "Check soil and irrigation-water EC/TDS and pH; confirm drainage before any leaching."
            )
        } else if (requiresLabTest(cropId) && !hasLabResult(state)) {
            condition(
                "المحصول حساس للملوحة والتحليل غير مكتمل؛ غياب الأعراض لا يثبت سلامة الماء أو التربة.",
                "This crop is salt-sensitive and the lab result is incomplete; no visible symptoms do not prove safe soil or water.",
                "الأفضل انتظار تحليل EC/TDS وpH؛ لا تتابع إلا بعد تأكيد مسؤوليتك ومراجعة مختص.",
                "Prefer waiting for EC/TDS and pH results; proceed only after confirming responsibility and consulting an agronomist."
            )
        } else if (hasLabResult(state) && state.salinitySeverity == "unknown") {
            condition(
                "أُدخلت أرقام المعمل لكن لم يُسجل تفسيرها لهذا المحصول.",
                "Lab values were entered but have not been interpreted for this crop.",
                "اطلب من المعمل أو المهندس تفسير النتائج قبل اعتماد الملاءمة.",
                "Ask the lab or an agronomist to interpret the results before relying on this verdict."
            )
        }

        if (state.soilType.isBlank() || state.soilType == "unknown") {
            condition(
                "نوع التربة غير معروف، لذلك لم تُقيّم ملاءمتها للجذور.",
                "Soil type is unknown, so root-zone suitability has not been assessed.",
                "تحقق من قوام التربة أو اطلب تحليلاً محلياً.",
                "Check soil texture or request a local soil test."
            )
        }
        when (state.drainage) {
            "poor" -> condition(
                "الماء يقف في الأرض حسب إجابتك؛ ده قد يضر الجذور.",
                "Your answer says water stands in the plot; this may harm roots.",
                "حسّن الصرف أولاً واطلب معاينة قبل الزراعة.",
                "Improve drainage first and request a field assessment before planting."
            )
            "", "unknown" -> condition(
                "الصرف غير محسوم من الإجابات.",
                "Drainage is not established by the answers.",
                "افحص سرعة نزول الماء بعد الري أو المطر.",
                "Check how quickly water drains after irrigation or rain."
            )
            "average" -> condition(
                "الصرف متوسط؛ يحتاج متابعة حتى لا تتجمع المياه حول الجذور.",
                "Drainage is average and needs monitoring to prevent water collecting around roots.",
                "راقب تجمع الماء وأصلح النقاط الضعيفة قبل التوسع.",
                "Watch for standing water and fix problem areas before expanding."
            )
        }
        if (state.waterSource in setOf("well", "mixed", "unknown", "")) {
            condition(
                "جودة مياه المصدر لم تُثبت بتحليل.",
                "The water-source quality has not been established by testing.",
                "حلل مياه الري، خصوصاً عند استخدام بئر أو خلط مصادر.",
                "Test irrigation water, especially when using a well or mixed sources."
            )
        }

        val month = state.plantingMonth
        val window = PlantingMonthCatalog.forCrop(cropId)
        if (month == null) {
            condition(
                "لم يُحدد شهر الزراعة.",
                "No planting month was selected.",
                "اختر شهراً مناسباً بعد مراجعة النافذة المحلية.",
                "Choose a month after checking the local planting window."
            )
        } else if (window != null && window.status(month) == PlantingMonthStatus.OUT_OF_SEASON) {
            condition(
                "الشهر المختار خارج النافذة الاسترشادية المسجلة لهذا المحصول.",
                "The selected month is outside this crop's recorded guidance window.",
                "انتظر نافذة مناسبة أو راجع مهندساً زراعياً قبل المتابعة.",
                "Wait for a suitable window or consult an agronomist before proceeding."
            )
        }

        if (status != SuitabilityStatus.NOT_SUITABLE && reasonsAr.isEmpty()) {
            reasonsAr += "الإجابات المسجلة لا تُظهر عائقاً واضحاً؛ راجع التوصية المحلية قبل التنفيذ."
            reasonsEn += "The recorded answers show no obvious blocker; confirm local advice before acting."
        }
        return SuitabilityResult(status, reasonsAr, reasonsEn, actionsAr.distinct(), actionsEn.distinct())
    }

    fun salinityMitigationNotes(state: PlantingWizardState, arabic: Boolean): List<String> {
        if (state.salinitySeverity !in setOf("moderate", "high") && state.salinity != "suspected") {
            return emptyList()
        }
        return if (arabic) listOf(
            "حلل مياه الري والتربة، وتابع الصرف قبل وضع أي برنامج غسيل؛ لا يوجد جدول غسيل تلقائي.",
            "استخدم المادة العضوية حسب تحليل التربة. الجبس الزراعي يُستخدم فقط إذا أكد التحليل مشكلة صودية وبإرشاد مختص.",
            "اختر السماد ومؤشره الملحي من تحليل موثوق وملصق المنتج؛ لا تُضاف جرعات تلقائية."
        ) else listOf(
            "Test irrigation water and soil and check drainage before planning leaching; no automatic leaching schedule is supplied.",
            "Use organic matter based on soil analysis. Apply gypsum only when testing confirms sodicity and a specialist advises it.",
            "Choose fertilizer and its salt index using a reliable analysis and product label; no automatic rates are supplied."
        )
    }
}
