package org.bibletranslationtools.orature.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.bibletranslationtools.orature.ui.components.TeleprompterActions
import org.bibletranslationtools.orature.ui.components.actionRow
import org.bibletranslationtools.orature.ui.screens.NarrationActions
import org.bibletranslationtools.orature.ui.screens.OratureNarrationContent
import org.bibletranslationtools.orature.ui.viewmodels.OratureChapterGridItem
import org.bibletranslationtools.orature.ui.viewmodels.OratureNarrationUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureVerseItem
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORD
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORDING_PAUSED
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORD_ACTIVE
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORD_AGAIN
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORD_AGAIN_PAUSED
import org.bibletranslationtools.otter.common.domain.narration.teleprompter.TeleprompterItemState.RECORD_DISABLED
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import androidx.compose.ui.unit.dp

/**
 * The narration page at phone, desktop and short-window sizes, and which verse the record bar acts
 * on. The waveform is a stand-in box: the real one reads the ViewModel every frame.
 */
@OptIn(ExperimentalTestApi::class)
class OratureNarrationLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private val texts = listOf(
        "Genesis", "Chapter 1", "In the beginning, God created the heavens and the earth",
        "The earth was without form and empty. Darkness was upon the surface of of the deep. " +
            "The Spirit of God was moving above the surface of the waters."
    )

    /** Book title, chapter title, verse 1, verse 2 — in the given states. */
    private fun verses(vararg states: TeleprompterItemState) = states.mapIndexed { i, state ->
        OratureVerseItem(
            index = i, label = if (i < 2) texts[i] else "${i - 1}", text = texts[i], isTitle = i < 2,
            state = state, isPlayEnabled = state == RECORD_AGAIN, isEditEnabled = false, isRecordAgainEnabled = true
        )
    }

    private fun state(verses: List<OratureVerseItem>) = OratureNarrationUiState(
        isLoading = false,
        bookTitle = "Genesis",
        activeChapterTitle = "1",
        activeChapterSort = 1,
        chapters = (1..50).map { OratureChapterGridItem(sort = it, title = "$it", completed = it < 3, selected = it == 1) },
        verses = verses,
        actionsEnabled = true,
        canRestartChapter = true
    )

    private val recorded = mutableListOf<Int>()

    private fun DesktopComposeUiTest.show(verses: List<OratureVerseItem>) {
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureNarrationContent(
                    uiState = state(verses),
                    editorConfiguredForChapter = true,
                    markerConfigured = true,
                    canEditExternally = true,
                    actions = NarrationActions(),
                    verseActions = TeleprompterActions(onRecordAgain = { recorded += it }),
                    workspace = { modifier -> Box(modifier.background(OratureColors.CardInset)) }
                )
            }
        }
    }

    @Test
    fun `with one title recorded the bar offers Record for the next row`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithText("Narrating").assertIsDisplayed()
            onNodeWithText("of 50").assertIsDisplayed()
            onNodeWithText("Record").assertIsDisplayed()
            onNodeWithText("Next").assertDoesNotExist()
            snapshot("narration-phone-record")
        }

    @Test
    fun `while recording the bar offers Pause and Next, and Resume when paused`() {
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD_ACTIVE, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithText("Pause").assertIsDisplayed()
            onNodeWithText("Next").assertIsDisplayed()
            snapshot("narration-phone-recording")
        }
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORDING_PAUSED, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithText("Resume").assertIsDisplayed()
            onNodeWithText("Next").assertIsDisplayed()
        }
    }

    @Test
    fun `tapping a recorded row turns the bar to Re-Record for that row`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            // The header names the book too; the row is the second "Genesis".
            onAllNodesWithText("Genesis")[1].performClick()
            onNodeWithText("Record").assertDoesNotExist()
            snapshot("narration-phone-rerecord")
            onNodeWithText("Re-Record").performClick()
            assertEquals(listOf(0), recorded)
            // Re-Record lets the picked row go: the bar is back on the row waiting to be recorded.
            onNodeWithText("Record").assertIsDisplayed()
        }

    @Test
    fun `with a recording paused, tapping a recorded row offers its Re-Record, and tapping it again Resume`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORDING_PAUSED, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithText("Resume").assertIsDisplayed()
            onAllNodesWithText("Genesis")[1].performClick()
            onNodeWithText("Resume").assertDoesNotExist()
            onNodeWithText("Re-Record").performClick()
            assertEquals(listOf(0), recorded)
            // Re-Record lets the pick go; here the state is fixed, so the paused verse is back.
            onNodeWithText("Resume").assertIsDisplayed()
        }

    @Test
    fun `tapping the picked row again gives the bar back to the row waiting to be recorded`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            onAllNodesWithText("Genesis")[1].performClick()
            onNodeWithText("Record").assertDoesNotExist()
            onAllNodesWithText("Genesis")[1].performClick()
            onNodeWithText("Record").assertIsDisplayed()
        }

    @Test
    fun `the page's options and a recorded row's options open as sheets`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            // The header's options button comes first; the recorded row's follows.
            onAllNodesWithContentDescription("Options")[0].performClick()
            onNodeWithText("Open Chapter In...").assertIsDisplayed()
            onNodeWithText("Edit Verse Markers").assertIsDisplayed()
            snapshot("narration-phone-options")
            onNodeWithText("Restart Chapter").performClick()
            onNodeWithText("Edit Verse Markers").assertDoesNotExist()

            onAllNodesWithContentDescription("Options")[1].performClick()
            onNodeWithText("Open In...").assertIsDisplayed()
            onNodeWithText("Import").assertIsDisplayed()
        }

    @Test
    fun `the chapter pill opens the chapter grid`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithText("of 50").performClick()
            onNodeWithText("50").assertIsDisplayed()
            snapshot("narration-phone-chapters")
        }

    @Test
    fun `a desktop window has the chapter's buttons in the header and the record buttons on each row`() =
        runDesktopComposeUiTest(width = 1600, height = 900) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            for (label in listOf("Undo", "Redo", "Open Chapter In...", "Edit Verse Markers", "Import", "Restart Chapter")) {
                onNodeWithContentDescription(label).assertIsDisplayed()
            }
            onNodeWithText("Play All").assertIsDisplayed()
            // Record on the row to record and, disabled, on the two after it.
            onAllNodesWithText("Record").assertCountEquals(3)
            onAllNodesWithText("Re-Record").assertCountEquals(1)
            onNodeWithText("Narrating").assertDoesNotExist()
            snapshot("narration-desktop")
        }

    @Test
    fun `on a desktop window every recorded verse has its own Re-Record`() =
        runDesktopComposeUiTest(width = 1600, height = 900) {
            show(verses(RECORD_AGAIN, RECORD_AGAIN, RECORD, RECORD_DISABLED))
            onAllNodesWithText("Re-Record").assertCountEquals(2)
            onAllNodesWithText("Re-Record")[1].performClick()
            assertEquals(listOf(1), recorded)
        }

    @Test
    fun `while recording on a desktop window the row has Pause and Next`() =
        runDesktopComposeUiTest(width = 1000, height = 800) {
            show(verses(RECORD_AGAIN, RECORD_AGAIN, RECORD_ACTIVE, RECORD_DISABLED))
            onNodeWithText("Pause").assertIsDisplayed()
            onNodeWithText("Next").assertIsDisplayed()
            snapshot("narration-desktop-recording")
        }

    @Test
    fun `scrolled away from the verse being recorded, Resume brings it back`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            val many = (0 until 30).map { i ->
                OratureVerseItem(
                    index = i, label = "${i + 1}", text = "Verse text ${i + 1}", isTitle = false,
                    state = when { i < 25 -> RECORD_AGAIN; i == 25 -> RECORD_ACTIVE; else -> RECORD_DISABLED },
                    isPlayEnabled = i < 25, isEditEnabled = false, isRecordAgainEnabled = true
                )
            }
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    OratureNarrationContent(
                        uiState = state(many), editorConfiguredForChapter = false, markerConfigured = false,
                        canEditExternally = false, actions = NarrationActions(), verseActions = TeleprompterActions(),
                        workspace = { modifier -> Box(modifier.background(OratureColors.CardInset)) }
                    )
                }
            }
            waitForIdle()
            onNodeWithText("Current: Verse 26").assertDoesNotExist()
            onNode(hasScrollToIndexAction()).performScrollToIndex(0)
            onNodeWithText("Current: Verse 26").assertIsDisplayed()
            snapshot("narration-desktop-scrolled")
            onNodeWithText("Resume").performClick()
            waitForIdle()
            onNodeWithText("Current: Verse 26").assertDoesNotExist()
            // At the top of the list, not just peeking in at the bottom of the 800dp window.
            val row = onNodeWithText("Verse text 26", substring = true).assertIsDisplayed().getBoundsInRoot()
            assertTrue(row.top < 600.dp, "verse 26 stopped at ${row.top}")
        }

    @Test
    fun `a short window keeps the row to record and the record bar on screen`() =
        runDesktopComposeUiTest(width = 800, height = 360) {
            show(verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED))
            // The waveform and transport scroll with the verses here, and the list has moved to the
            // row that is next to record.
            // (the chapter pill says "Chapter 1" too; the row is the second)
            onAllNodesWithText("Chapter 1")[1].assertIsDisplayed()
            onNodeWithText("Record").assertIsDisplayed()
            snapshot("narration-short")
        }

    @Test
    fun `undo is disabled when there is nothing to undo`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show(verses(RECORD, RECORD_DISABLED, RECORD_DISABLED, RECORD_DISABLED))
            onNodeWithContentDescription("Undo").assertIsNotEnabled()
        }

    @Test
    fun `the record bar acts on the row being recorded, else the picked one, else the next`() {
        val idle = verses(RECORD_AGAIN, RECORD, RECORD_DISABLED, RECORD_DISABLED)
        assertEquals(1, actionRow(idle, selectedIndex = null)?.index)
        assertEquals(0, actionRow(idle, selectedIndex = 0)?.index)
        // A row that has no recording cannot be picked.
        assertEquals(1, actionRow(idle, selectedIndex = 3)?.index)
        // Recording wins over a pick, and so does a paused re-record (nothing else can be re-recorded then).
        assertEquals(1, actionRow(verses(RECORD_AGAIN, RECORD_ACTIVE, RECORD_DISABLED, RECORD_DISABLED), selectedIndex = 0)?.index)
        assertEquals(1, actionRow(verses(RECORD_AGAIN, RECORD_AGAIN_PAUSED, RECORD_DISABLED, RECORD_DISABLED), selectedIndex = 0)?.index)
        // A paused first recording gives way to a pick, and comes back without one.
        val paused = verses(RECORD_AGAIN, RECORDING_PAUSED, RECORD_DISABLED, RECORD_DISABLED)
        assertEquals(0, actionRow(paused, selectedIndex = 0)?.index)
        assertEquals(1, actionRow(paused, selectedIndex = null)?.index)
        // A finished chapter with nothing picked has no bar.
        assertNull(actionRow(verses(RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN, RECORD_AGAIN), selectedIndex = null))
    }
}
