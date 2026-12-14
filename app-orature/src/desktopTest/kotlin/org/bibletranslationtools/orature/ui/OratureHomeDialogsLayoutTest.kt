package org.bibletranslationtools.orature.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import org.bibletranslationtools.orature.ui.components.OratureContributorContent
import org.bibletranslationtools.orature.ui.components.OratureExportProjectContent
import org.bibletranslationtools.orature.ui.components.OratureProgressDialog
import org.bibletranslationtools.orature.ui.components.OratureToast
import org.bibletranslationtools.orature.ui.components.ToastKind
import org.bibletranslationtools.orature.ui.components.showToast
import org.bibletranslationtools.orature.ui.viewmodels.OratureContributorUiState
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportChapter
import org.bibletranslationtools.orature.ui.viewmodels.OratureExportUiState
import org.bibletranslationtools.otter.common.domain.project.exporter.ChapterStatus
import org.bibletranslationtools.otter.common.domain.project.exporter.ExportType
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Home's dialogs and toasts: export, contributors, the progress dialog and a toast. Each test
 * writes what it rendered to build/ui-snapshots, to look at.
 */
@OptIn(ExperimentalTestApi::class)
class OratureHomeDialogsLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private fun chapter(sort: Int, done: Boolean) = OratureExportChapter(
        sort = sort,
        progress = if (done) 1.0 else 0.4,
        selectable = done,
        selected = false,
        status = ChapterStatus(anyAudioRecorded = true, audioRecorded = done, verseMarkersPlaced = done)
    )

    @Test
    fun `the export dialog lists the kinds beside the chapters and exports only with a chapter chosen`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            var state by mutableStateOf(
                OratureExportUiState(
                    isLoading = false,
                    bookTitle = "Genesis",
                    chapters = listOf(chapter(1, true), chapter(2, true), chapter(3, false)),
                    selectedType = ExportType.LISTEN,
                    estimatedSizeBytes = 109L * 1024 * 1024
                )
            )
            var chosen: ExportType? = null
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    OratureExportProjectContent(
                        state = state,
                        onDismiss = {},
                        onSelectType = { chosen = it },
                        onToggleChapter = { sort ->
                            state = state.copy(chapters = state.chapters.map { if (it.sort == sort) it.copy(selected = !it.selected) else it })
                        },
                        onToggleAll = {},
                        onExport = {}
                    )
                }
            }
            onNodeWithText("Genesis Export").assertIsDisplayed()
            onNodeWithText("Export Book").assertIsNotEnabled()
            onNodeWithText("Backup").performClick()
            assertEquals(ExportType.BACKUP, chosen)
            snapshot("dialog-export-desktop")
        }

    @Test
    fun `the contributors dialog has Cancel and Save`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            var saved = false
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    OratureContributorContent(
                        state = OratureContributorUiState(isLoading = false, contributors = listOf("Bob Smith", "Ann Lee")),
                        onAdd = {}, onEdit = { _, _ -> }, onRemove = {}, onSave = { saved = true }, onDismiss = {}
                    )
                }
            }
            onNodeWithText("Bob Smith").assertIsDisplayed()
            onNodeWithText("Cancel").assertIsDisplayed()
            snapshot("dialog-contributors-desktop")
            onNodeWithText("Save").performClick()
            assertEquals(true, saved)
        }

    @Test
    fun `on a phone both dialogs keep their buttons in reach`() =
        runDesktopComposeUiTest(width = 360, height = 640) {
            var showExport by mutableStateOf(true)
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    if (showExport) {
                        OratureExportProjectContent(
                            state = OratureExportUiState(isLoading = false, bookTitle = "Genesis", chapters = (1..50).map { chapter(it, true) }),
                            onDismiss = {}, onSelectType = {}, onToggleChapter = {}, onToggleAll = {}, onExport = {}
                        )
                    } else {
                        OratureContributorContent(
                            state = OratureContributorUiState(isLoading = false, contributors = (1..12).map { "Contributor $it" }),
                            onAdd = {}, onEdit = { _, _ -> }, onRemove = {}, onSave = {}, onDismiss = {}
                        )
                    }
                }
            }
            onNodeWithText("Export Book").assertIsDisplayed()
            snapshot("dialog-export-phone")
            showExport = false
            onNodeWithText("Save").assertIsDisplayed()
            onNodeWithText("Cancel").assertIsDisplayed()
            snapshot("dialog-contributors-phone")
        }

    @Test
    fun `a backup shows the progress dialog and a warning toast has its action and close`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    val host = remember { SnackbarHostState() }
                    LaunchedEffect(Unit) { host.showToast("Project deleted", ToastKind.WARNING, actionLabel = "Undo") }
                    Box(Modifier.fillMaxSize()) {
                        OratureProgressDialog("Please wait while Orature finishes exporting your book.")
                        SnackbarHost(host, Modifier.align(Alignment.BottomCenter)) { OratureToast(it) }
                    }
                }
            }
            onNodeWithText("Please wait while Orature finishes exporting your book.").assertIsDisplayed()
            onNodeWithText("Project deleted").assertIsDisplayed()
            onNodeWithText("Undo").assertIsDisplayed()
            onNodeWithContentDescription("Close").assertIsDisplayed()
            snapshot("dialog-progress-and-toast-desktop")
        }

    @Test
    fun `on a phone a toast puts its buttons under the message`() =
        runDesktopComposeUiTest(width = 360, height = 640) {
            val message = "Genesis (Tagalog) was imported successfully."
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    val host = remember { SnackbarHostState() }
                    LaunchedEffect(Unit) { host.showToast(message, ToastKind.SUCCESS, actionLabel = "Open Book") }
                    Box(Modifier.fillMaxSize()) {
                        SnackbarHost(host, Modifier.align(Alignment.BottomCenter)) { OratureToast(it) }
                    }
                }
            }
            val text = onNodeWithText(message).getUnclippedBoundsInRoot()
            val action = onNodeWithText("Open Book").getUnclippedBoundsInRoot()
            assertTrue(text.right - text.left > 180.dp, "the message is only ${text.right - text.left} wide")
            assertTrue(action.top >= text.bottom, "the action ${action} should be under the message ${text}")
            snapshot("toast-phone")
        }
}
