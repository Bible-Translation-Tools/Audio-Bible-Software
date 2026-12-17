package org.bibletranslationtools.bttrecorder2.ui

import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class AppLocaleTest {

    @Test
    fun systemDefaultRestoresTheLocaleTheAppStartedWith() {
        val system = Locale.getDefault()
        try {
            AppLocale.apply("es")
            assertEquals("es", Locale.getDefault().language)

            AppLocale.apply(null)
            assertEquals(system, Locale.getDefault())
        } finally {
            Locale.setDefault(system)
        }
    }

    @Test
    fun arabicIsLaidOutRightToLeft() {
        assertEquals(LayoutDirection.Rtl, AppLocale.layoutDirection("ar"))
        assertEquals(LayoutDirection.Ltr, AppLocale.layoutDirection("es"))
    }
}
