package org.bibletranslationtools.orature.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.bibletranslationtools.orature.ui.screens.CenterPaneMode
import org.bibletranslationtools.orature.ui.screens.OratureHomeContent
import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureHomeUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupKey
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupUiModel
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * The home screen at phone and desktop window sizes: one pane with back, or two side by side.
 * Each test also writes what it rendered to build/ui-snapshots, to compare with the Figma frames.
 */
@OptIn(ExperimentalTestApi::class)
class OratureHomeLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private fun group(target: String, targetSlug: String, booksStarted: Int) = OratureProjectGroupUiModel(
        key = OratureProjectGroupKey("en", targetSlug, "ulb", ProjectMode.NARRATION),
        sourceLanguageName = "English",
        targetLanguageName = target,
        mode = ProjectMode.NARRATION,
        resourceSlug = "ulb",
        modifiedTs = null,
        books = listOf("gen" to "Genesis", "exo" to "Exodus", "lev" to "Leviticus", "num" to "Numbers", "mat" to "Matthew")
            .mapIndexed { i, (slug, title) ->
                OratureBookUiModel(
                    id = i + 1,
                    slug = slug,
                    title = title,
                    anthology = if (slug == "mat") Anthology.NEW_TESTAMENT else Anthology.OLD_TESTAMENT,
                    progress = if (i < booksStarted) 1.0 / (i + 1) else 0.0,
                    sort = i + 1,
                    hasSourceAudio = i < 3,
                    mode = ProjectMode.NARRATION
                )
            }
    )

    private val groups = listOf(group("English", "en", booksStarted = 3), group("Tagalog", "tl", booksStarted = 1))

    private fun DesktopComposeUiTest.showHome() {
        var selected by mutableStateOf(groups.first().key)
        var centerMode by mutableStateOf(CenterPaneMode.BOOK_TABLE)
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureHomeContent(
                    uiState = OratureHomeUiState(isLoading = false, projectGroups = groups, selectedGroupKey = selected),
                    wizardState = WizardUiState(),
                    centerMode = centerMode,
                    onSelectGroup = { selected = it },
                    onBookSearchQueryChange = {},
                    onBookClick = {},
                    onScheduleGroupDelete = {},
                    onUndoGroupDelete = {},
                    onDeleteBook = {},
                    onNewProjectClick = { centerMode = CenterPaneMode.WIZARD },
                    onImportClick = {},
                    onWizardModeSelected = {},
                    onWizardBack = { centerMode = CenterPaneMode.BOOK_TABLE },
                    onWizardLanguageSelected = {},
                    onWizardResourceVersionSelected = {},
                    onWizardSourceSearchChange = {},
                    onWizardTargetSearchChange = {}
                )
            }
        }
    }

    private fun DesktopComposeUiTest.snapshot(name: String) {
        waitForIdle()
        val file = File("build/ui-snapshots/$name.png").apply { parentFile.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", file)
    }

    @Test
    fun `a phone shows projects alone, then a project's books with a way back`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            showHome()
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Tagalog").assertIsDisplayed()
            onNodeWithText("Genesis").assertDoesNotExist()
            snapshot("home-phone-projects")

            onNodeWithText("Tagalog").performClick()
            onNodeWithText("Genesis").assertIsDisplayed()
            snapshot("home-phone-books")

            onNodeWithContentDescription("Go Back").performClick()
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Genesis").assertDoesNotExist()
        }

    @Test
    fun `cancelling the new-project wizard on a phone returns to projects`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            showHome()
            onNodeWithContentDescription("New Project").performClick()
            onNodeWithText("Projects").assertDoesNotExist()

            onNodeWithContentDescription("Go Back").performClick()
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithContentDescription("New Project").assertIsDisplayed()
        }

    @Test
    fun `a desktop window shows projects and books side by side`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            showHome()
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Genesis").assertIsDisplayed()
            onNodeWithContentDescription("Go Back").assertDoesNotExist()
            snapshot("home-desktop")
        }

    @Test
    fun `a book's options and the filter open as sheets, and a testament chip narrows the list`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            showHome()
            onNodeWithText("Tagalog").performClick()
            onNodeWithText("OLD TESTAMENT • 4").assertIsDisplayed()

            onAllNodesWithContentDescription("Options")[1].performClick()
            onNodeWithText("100% recorded").assertIsDisplayed()
            onNodeWithText("Delete Book").assertIsDisplayed()
            snapshot("home-phone-book-sheet")
            onNodeWithText("Open Book").performClick()
            onNodeWithText("Delete Book").assertDoesNotExist()

            onNodeWithContentDescription("Filter").performClick()
            snapshot("home-phone-filter")
            onNodeWithText("Not Started").performClick()
            onNodeWithText("Apply Filter").performClick()
            onNodeWithText("Genesis").assertDoesNotExist()
            onNodeWithText("Numbers").assertIsDisplayed()

            onNodeWithText("New Testament").performClick()
            onNodeWithText("Numbers").assertDoesNotExist()
            onNodeWithText("NEW TESTAMENT • 1").assertIsDisplayed()
        }

    @Test
    fun `the info button opens the project's details`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            showHome()
            onAllNodesWithContentDescription("Info").onFirst().performClick()
            onNodeWithText("Books started").assertIsDisplayed()
            onNodeWithText("3").assertIsDisplayed()
            onNodeWithText("Source Language").assertIsDisplayed()
            snapshot("home-phone-info")
        }
}
