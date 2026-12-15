package org.bibletranslationtools.orature.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.screens.CenterPaneMode
import org.bibletranslationtools.orature.ui.screens.OratureHomeContent
import org.bibletranslationtools.orature.ui.viewmodels.OratureBookUiModel
import org.bibletranslationtools.orature.ui.viewmodels.OratureHomeUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupKey
import org.bibletranslationtools.orature.ui.viewmodels.OratureProjectGroupUiModel
import org.bibletranslationtools.orature.ui.viewmodels.WizardUiState
import org.bibletranslationtools.otter.common.data.primitives.Anthology
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The home screen at phone and desktop window sizes: one pane with back, or two side by side.
 * Each test also writes what it rendered to build/ui-snapshots, to look at.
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

    private val undone = mutableListOf<OratureProjectGroupKey>()

    private val groups = listOf(group("English", "en", booksStarted = 3), group("Tagalog", "tl", booksStarted = 1))

    private fun DesktopComposeUiTest.showHome(
        groups: List<OratureProjectGroupUiModel> = this@OratureHomeLayoutTest.groups,
        error: String? = null
    ) {
        var selected by mutableStateOf(groups.firstOrNull()?.key)
        var centerMode by mutableStateOf(CenterPaneMode.BOOK_TABLE)
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureHomeContent(
                    uiState = OratureHomeUiState(isLoading = false, projectGroups = groups, selectedGroupKey = selected, error = error),
                    wizardState = WizardUiState(),
                    centerMode = centerMode,
                    onSelectGroup = { selected = it },
                    onBookSearchQueryChange = {},
                    onBookClick = {},
                    onScheduleGroupDelete = {},
                    onUndoGroupDelete = { undone += it },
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

    @Test
    fun `a phone shows why the projects failed to load`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            showHome(groups = emptyList(), error = "Couldn't load projects")
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Couldn't load projects").assertIsDisplayed()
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
    fun `a desktop window shows the books as a table that sorts and filters`() =
        runDesktopComposeUiTest(width = 1600, height = 900) {
            showHome()
            onNodeWithText("Book Name").assertIsDisplayed()
            onNodeWithText("gen").assertIsDisplayed()
            fun top(title: String) = onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
            assertTrue(top("Genesis") < top("Exodus"))
            snapshot("home-desktop-table")

            onNodeWithText("Book Name").performClick()
            assertTrue(top("Exodus") < top("Genesis"))

            onNodeWithText("Anthology").performClick()
            onNode(hasText("New Testament") and hasAnyAncestor(isPopup())).performClick()
            onNodeWithText("Genesis").assertDoesNotExist()
            onNodeWithText("Anthology (1)").assertIsDisplayed()
            onNodeWithText("4 Books Hidden").assertIsDisplayed()
            snapshot("home-desktop-filtered")
        }

    @Test
    fun `on a desktop window the book and project options open as menus`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            showHome()
            onAllNodesWithContentDescription("Options")[1].performClick()
            onNodeWithText("Open Book").assertIsDisplayed()
            onNodeWithText("100% recorded").assertDoesNotExist()
            snapshot("home-desktop-book-menu")
            onNodeWithText("Open Book").performClick()
            onNodeWithText("Open Book").assertDoesNotExist()

            onAllNodesWithContentDescription("Options")[0].performClick()
            onNodeWithText("Import").assertIsDisplayed()
            onNodeWithText("Modify Contributors").assertIsDisplayed()
            snapshot("home-desktop-project-menu")
        }

    @Test
    fun `on a desktop window the wizard's project shows as a card among the projects`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            showHome()
            onNodeWithContentDescription("New Project").performClick()
            onNodeWithText("Pick a Project Type (1 of 4)").assertIsDisplayed()
            onNodeWithText("New Project").assertIsDisplayed()
            snapshot("home-desktop-wizard")
        }

    @Test
    fun `a desktop window with no project shows how to start`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            showHome(groups = emptyList())
            onNodeWithText("Home").assertIsDisplayed()
            onNodeWithText("Create a Project to Get Started").assertIsDisplayed()
            snapshot("home-desktop-empty")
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

            // The project's options sheet imports too, as the desktop menu does.
            onAllNodesWithContentDescription("Options")[0].performClick()
            onNodeWithText("Import").assertIsDisplayed()
            onNodeWithText("Modify Contributors").assertIsDisplayed()
            snapshot("home-phone-project-options")
            onNodeWithText("Import").performClick()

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

    @Test
    fun `crossing 840dp keeps the testament filter and the open wizard`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            // A stand-in window whose width the test changes, as rotating or resizing does.
            var width by mutableStateOf(1280)
            val window = object : WindowInfo {
                override val isWindowFocused = true
                override val containerSize get() = IntSize(width, 800)
                override val containerDpSize get() = DpSize(width.dp, 800.dp)
            }
            var selected by mutableStateOf(groups.first().key)
            var centerMode by mutableStateOf(CenterPaneMode.BOOK_TABLE)
            setContent {
                CompositionLocalProvider(LocalWindowInfo provides window, LocalDensity provides Density(1f)) {
                    MaterialTheme(typography = oratureTypography()) {
                        OratureHomeContent(
                            uiState = OratureHomeUiState(isLoading = false, projectGroups = groups, selectedGroupKey = selected),
                            wizardState = WizardUiState(),
                            centerMode = centerMode,
                            onSelectGroup = { selected = it },
                            onBookSearchQueryChange = {}, onBookClick = {}, onScheduleGroupDelete = {}, onUndoGroupDelete = {},
                            onDeleteBook = {}, onNewProjectClick = { centerMode = CenterPaneMode.WIZARD }, onImportClick = {},
                            onWizardModeSelected = {}, onWizardBack = { centerMode = CenterPaneMode.BOOK_TABLE },
                            onWizardLanguageSelected = {}, onWizardResourceVersionSelected = {},
                            onWizardSourceSearchChange = {}, onWizardTargetSearchChange = {}
                        )
                    }
                }
            }
            onNodeWithText("Anthology").performClick()
            onNode(hasText("New Testament") and hasAnyAncestor(isPopup())).performClick()
            onNodeWithText("Anthology (1)").assertIsDisplayed()

            // The phone opens on Projects; the books it opens keep the testament chosen on desktop.
            width = 390
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Tagalog").performClick()
            onNodeWithText("NEW TESTAMENT • 1").assertIsDisplayed()
            onNodeWithText("Genesis").assertDoesNotExist()

            width = 1280
            onNodeWithContentDescription("New Project").performClick()
            onNodeWithText("Pick a Project Type (1 of 4)").assertIsDisplayed()
            width = 390
            onNodeWithText("Pick a Project Type (1 of 4)").assertIsDisplayed()
        }

    @Test
    fun `on a phone deleting a project goes back to Projects with Undo still offered`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            val fresh = group("Afar", "aa", booksStarted = 0)
            showHome(groups = listOf(fresh) + groups)
            onNodeWithText("Afar").performClick()
            onAllNodesWithContentDescription("Options")[0].performClick()
            onNodeWithText("Delete Project").performClick()
            onNodeWithText("Projects").assertIsDisplayed()
            onNodeWithText("Undo").assertIsDisplayed()
            snapshot("home-phone-deleted")
            onNodeWithText("Undo").performClick()
            waitUntil(timeoutMillis = 2_000) { undone.isNotEmpty() }
            assertEquals(listOf(fresh.key), undone)
        }
}
