package org.bibletranslationtools.orature.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** The shell's navigation at both sides of the 840dp breakpoint. */
@OptIn(ExperimentalTestApi::class)
class OratureShellLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private fun DesktopComposeUiTest.showShell(isHome: Boolean) = setContent {
        MaterialTheme(typography = oratureTypography()) {
            OratureShellLayout(isSplash = false, isHome = isHome, locked = false, onHome = {}) { Text("content") }
        }
    }

    @Test
    fun `a small tablet in portrait gets the mobile bottom bar on Home`() =
        runDesktopComposeUiTest(width = 700, height = 1000) {
            showShell(isHome = true)
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Resources").assertIsDisplayed()
            snapshot("shell-700")
        }

    @Test
    fun `the mobile layout has no navigation off Home`() =
        runDesktopComposeUiTest(width = 700, height = 1000) {
            showShell(isHome = false)
            onNodeWithText("Projects").assertDoesNotExist()
            onNodeWithText("content").assertIsDisplayed()
        }

    @Test
    fun `a desktop window gets the rail with Home, Resources, Settings and Info`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            showShell(isHome = false)
            listOf("Home", "Resources", "Settings", "Info").forEach { onNodeWithText(it).assertIsDisplayed() }
            onNodeWithText("Projects").assertDoesNotExist()
            snapshot("shell-1280")
        }
}
