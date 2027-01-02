package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AgroGlossaryTest {
    @Test
    fun fieldTermsResolveToLocalizedResourcesAndUnknownTermsUseGeneralFallback() {
        val arabic = AgroGlossary.resourceIds(AgroGlossary.PHI, "ar")
        val english = AgroGlossary.resourceIds(AgroGlossary.PHI, "en-US")
        val fallback = AgroGlossary.resourceIds("missing-term", "ar")

        assertNotEquals(arabic.title, english.title)
        assertEquals(AgroGlossary.resourceIds(AgroGlossary.GENERAL, "ar"), fallback)
    }
}
