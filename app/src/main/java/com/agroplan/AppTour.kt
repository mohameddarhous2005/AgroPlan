package com.agroplan

enum class TourTarget { NONE, HOME, CROPS, WEATHER, CAMERA, FARM_LOG, SETTINGS }

data class TourStep(
    val section: Int,
    val target: TourTarget,
    val titleAr: String,
    val titleEn: String,
    val bodyAr: String,
    val bodyEn: String
)

data class TourProgress(val index: Int = 0, val finished: Boolean = false) {
    fun next(stepCount: Int): TourProgress =
        if (index >= stepCount - 1) copy(finished = true) else copy(index = index + 1)

    fun back(): TourProgress = copy(index = (index - 1).coerceAtLeast(0), finished = false)

    fun skipSection(steps: List<TourStep>): TourProgress {
        val currentSection = steps.getOrNull(index)?.section ?: return copy(finished = true)
        val nextIndex = (index + 1 until steps.size).firstOrNull { steps[it].section != currentSection }
        return if (nextIndex == null) copy(finished = true) else copy(index = nextIndex)
    }
}

val agroPlanTourSteps = listOf(
    TourStep(0, TourTarget.NONE, "أهلاً بك في مزرعتي", "Welcome to AgroPlan", "جولة قصيرة تشرح الأقسام الأساسية. لا تُضاف أي بيانات تجريبية، ويمكنك التخطي في أي وقت.", "A short tour of the main sections. No demo data is added; you can skip at any time."),
    TourStep(1, TourTarget.HOME, "الرئيسية", "Home", "تابع حالة الأرض والطقس ومهام الموسم من هنا.", "Review your plot, local weather, and seasonal tasks here."),
    TourStep(2, TourTarget.CROPS, "المحاصيل والخطط", "Crops and plans", "أضف محاصيل أرضك وافتح خطة الرعاية المناسبة.", "Add your crops and open their care plans."),
    TourStep(3, TourTarget.WEATHER, "الطقس والرش", "Weather and spray", "توقعات محلية وإرشادات نافذة الرش حسب موقع الأرض.", "Local forecast and spray-window guidance based on this plot's location."),
    TourStep(4, TourTarget.CAMERA, "الكاميرا الذكية", "Smart camera", "افحص صورة النبات مع الرجوع إلى المكتبة الزراعية المحلية.", "Inspect plant photos with the bundled agricultural reference library."),
    TourStep(5, TourTarget.FARM_LOG, "سجل المزرعة", "Farm log", "راجع العمليات والملاحظات والمصروفات المسجلة للأرض.", "Review records, notes, and costs saved for the plot."),
    TourStep(6, TourTarget.SETTINGS, "الإعدادات", "Settings", "بدّل المظهر والأداء واللغة، وأدر أدوات التطبيق.", "Change visual experience, performance, language, and app tools.")
)
