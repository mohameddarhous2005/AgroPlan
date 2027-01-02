package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test
    fun languageTagsResolveAndToggleBetweenLocalizedAppNames() {
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromTag("ar-EG"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-GB"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.ARABIC.toggled())
        assertEquals(AppLanguage.ARABIC, AppLanguage.ENGLISH.toggled())
    }
}
