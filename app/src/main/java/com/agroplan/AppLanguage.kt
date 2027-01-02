package com.agroplan

enum class AppLanguage(val tag: String) {
    ARABIC("ar"),
    ENGLISH("en");

    fun toggled(): AppLanguage = if (this == ARABIC) ENGLISH else ARABIC

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            if (tag?.startsWith("en", ignoreCase = true) == true) ENGLISH else ARABIC
    }
}
