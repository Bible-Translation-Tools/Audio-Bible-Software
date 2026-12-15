package org.bibletranslationtools.orature.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import org.bibletranslationtools.otter.common.data.primitives.Language
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.components.OratureProjectWizardSection
import org.bibletranslationtools.orature.ui.viewmodels.WizardStep
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The project wizard: where the search field goes at each width, the types and the language table. */
@OptIn(ExperimentalTestApi::class)
class OratureWizardLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private val languages = listOf(
        Language("en", "English", "English", "ltr", true, "Europe"),
        Language("fr", "Français", "French", "ltr", true, "Europe"),
        Language("aa", "Afaraf", "Afar", "ltr", false, "Africa")
    )

    private fun DesktopComposeUiTest.showStep(step: WizardStep, languages: List<Language> = this@OratureWizardLayoutTest.languages) {
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureProjectWizardSection(
                    state = WizardUiState(step = step, sourceLanguages = languages),
                    onModeSelected = {}, onBack = {}, onLanguageSelected = {}, onResourceVersionSelected = {},
                    onSourceSearchQueryChange = {}, onTargetSearchQueryChange = {}
                )
            }
        }
    }

    @Test
    fun `on a 360dp phone the search field is under the title, which keeps its width`() =
        runDesktopComposeUiTest(width = 360, height = 700) {
            showStep(WizardStep.SELECT_SOURCE_LANGUAGE)
            val title = onNodeWithText("Pick a Source Language (2 of 4)").getUnclippedBoundsInRoot()
            val search = onNodeWithText("Search").getUnclippedBoundsInRoot()
            assertTrue(search.top >= title.bottom, "search $search should be under the title $title")
            // Beside the field the title had about 40dp and broke after every few letters.
            assertTrue(title.right - title.left > 200.dp, "title is only ${title.right - title.left} wide")
            snapshot("wizard-phone-360")
        }

    @Test
    fun `a wide window keeps the search field beside the title`() =
        runDesktopComposeUiTest(width = 900, height = 700) {
            showStep(WizardStep.SELECT_SOURCE_LANGUAGE)
            val title = onNodeWithText("Pick a Source Language (2 of 4)").getUnclippedBoundsInRoot()
            val search = onNodeWithText("Search").getUnclippedBoundsInRoot()
            assertTrue(search.left >= title.right, "search $search should be beside the title $title")
        }

    @Test
    fun `a desktop window lists the project types with Select and the languages with every column`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            var step by mutableStateOf(WizardStep.SELECT_TYPE)
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    OratureProjectWizardSection(
                        state = WizardUiState(step = step, sourceLanguages = languages),
                        onModeSelected = { step = WizardStep.SELECT_SOURCE_LANGUAGE }, onBack = {}, onLanguageSelected = {},
                        onResourceVersionSelected = {}, onSourceSearchQueryChange = {}, onTargetSearchQueryChange = {}
                    )
                }
            }
            onNodeWithText("Narration").assertIsDisplayed()
            snapshot("wizard-desktop-types")
            onAllNodesWithText("Select")[1].performClick()
            onNodeWithText("Anglicized").assertIsDisplayed()
            onNodeWithText("Gateway").assertIsDisplayed()
            onNodeWithText("Afaraf").assertIsDisplayed()
            snapshot("wizard-desktop-languages")
        }

    @Test
    fun `the Language header sorts up, then down, then back to the search order`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            // The wizard lists languages by code. By name the Arabic script sorts after the Latin,
            // and "Éwé" with the E's, not after every unaccented letter.
            val arabic = Language("ar", "العربية", "Arabic", "rtl", true, "Asia")
            val ewe = Language("ee", "Éwé", "Ewe", "ltr", false, "Africa")
            showStep(WizardStep.SELECT_SOURCE_LANGUAGE, languages + arabic + ewe)
            val byCode = listOf("Afaraf", "العربية", "Éwé", "English", "Français")
            fun order() = byCode.sortedBy { onAllNodesWithText(it)[0].fetchSemanticsNode().boundsInRoot.top }
            assertEquals(byCode, order())
            onNodeWithText("Language").performClick()
            assertEquals(listOf("Afaraf", "English", "Éwé", "Français", "العربية"), order())
            onNodeWithText("Language").performClick()
            assertEquals(listOf("العربية", "Français", "Éwé", "English", "Afaraf"), order())
            onNodeWithText("Language").performClick()
            assertEquals(byCode, order())
        }

    @Test
    fun `a phone leaves the Anglicized and Gateway columns out`() =
        runDesktopComposeUiTest(width = 360, height = 700) {
            showStep(WizardStep.SELECT_SOURCE_LANGUAGE)
            onNodeWithText("Afaraf").assertIsDisplayed()
            onNodeWithText("Anglicized").assertDoesNotExist()
            snapshot("wizard-phone-languages")
        }
}
