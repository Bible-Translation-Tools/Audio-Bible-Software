package org.bibletranslationtools.orature.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.components.OratureProjectWizardSection
import org.bibletranslationtools.orature.ui.viewmodels.WizardStep
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** The project wizard's header: where the search field goes at each width. */
@OptIn(ExperimentalTestApi::class)
class OratureWizardLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private fun DesktopComposeUiTest.showSourceLanguageStep() {
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureProjectWizardSection(
                    state = WizardUiState(step = WizardStep.SELECT_SOURCE_LANGUAGE),
                    onModeSelected = {}, onBack = {}, onLanguageSelected = {}, onResourceVersionSelected = {},
                    onSourceSearchQueryChange = {}, onTargetSearchQueryChange = {}
                )
            }
        }
    }

    @Test
    fun `on a 360dp phone the search field is under the title, which keeps its width`() =
        runDesktopComposeUiTest(width = 360, height = 700) {
            showSourceLanguageStep()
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
            showSourceLanguageStep()
            val title = onNodeWithText("Pick a Source Language (2 of 4)").getUnclippedBoundsInRoot()
            val search = onNodeWithText("Search").getUnclippedBoundsInRoot()
            assertTrue(search.left >= title.right, "search $search should be beside the title $title")
        }
}
