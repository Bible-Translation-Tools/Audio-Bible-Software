package org.bibletranslationtools.orature.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.bibletranslationtools.orature.services.OratureVerseText
import org.bibletranslationtools.orature.ui.screens.OratureMarkerSheet
import org.bibletranslationtools.orature.ui.screens.OratureVerseMarkerContent
import org.bibletranslationtools.orature.ui.screens.VerseMarkerActions
import org.bibletranslationtools.orature.ui.viewmodels.OratureMarkerInfo
import org.bibletranslationtools.orature.ui.viewmodels.OratureVerseMarkerUiState
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The verse marker editor at phone and wide-window sizes. The waveform is a stand-in box: the real one
 * reads the ViewModel every frame.
 */
@OptIn(ExperimentalTestApi::class)
class OratureVerseMarkerLayoutTest {
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun useEnglish() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun restoreLocale() = Locale.setDefault(systemLocale)

    private val state = OratureVerseMarkerUiState(
        markers = listOf(OratureMarkerInfo(verseIndex = 0, location = 0, label = "1", movable = true)),
        isLoading = false,
        hasContent = true,
        actionTitle = "Add Verse Markers",
        contentTitle = "Genesis 1",
        placedCount = 4,
        totalCount = 33,
        highlightedIndex = 0,
        sourceText = listOf(
            "In the beginning, God created the heavens and the earth",
            "The earth was without form and empty. Darkness was upon the surface of of the deep.",
            "God said, \"Let there be light,\" and there was light.",
            "God saw the light, that it was good. He divided the light from the darkness."
        ).mapIndexed { i, text -> OratureVerseText(index = i, label = "${i + 1}", text = text) }
    )

    private var added = 0
    private var continued = 0

    private fun DesktopComposeUiTest.show() {
        setContent {
            MaterialTheme(typography = oratureTypography()) {
                OratureVerseMarkerContent(
                    uiState = state,
                    actions = VerseMarkerActions(onAddMarker = { added++ }, onContinue = { continued++ }),
                    waveform = { modifier -> Box(modifier.background(OratureColors.WaveformBackground)) }
                )
            }
        }
    }

    @Test
    fun `a phone stacks the source text, the waveform and the controls`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show()
            onNodeWithText("Genesis 1").assertIsDisplayed()
            onNodeWithText("SOURCE TEXT").assertIsDisplayed()
            onNodeWithContentDescription("Undo").assertIsNotEnabled()
            snapshot("marker-phone")

            onNodeWithText("Add Verse Marker").performClick()
            onNodeWithText("Continue").performClick()
            assertEquals(1 to 1, added to continued)
        }

    @Test
    fun `zooming the source text steps between 75 and 200 percent`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            show()
            onNodeWithText("100%").assertIsDisplayed()
            onNodeWithContentDescription("Zoom in").performClick()
            onNodeWithText("125%").assertIsDisplayed()
            repeat(2) { onNodeWithContentDescription("Zoom out").performClick() }
            onNodeWithText("75%").assertIsDisplayed()
            onNodeWithContentDescription("Zoom out").assertIsNotEnabled()
        }

    @Test
    fun `a wide window puts the verses beside the waveform under a one-line title`() =
        runDesktopComposeUiTest(width = 1280, height = 800) {
            show()
            onNodeWithText("Add Verse Markers: Genesis 1").assertIsDisplayed()
            onNodeWithText("SOURCE TEXT").assertDoesNotExist()
            onNodeWithText("Continue").performClick()
            assertEquals(1, continued)
            snapshot("marker-desktop")
        }

    @Test
    fun `a marker's sheet names it, says where it is, and deletes it`() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            var deleted = 0
            setContent {
                MaterialTheme(typography = oratureTypography()) {
                    OratureMarkerSheet(
                        marker = OratureMarkerInfo(verseIndex = 3, location = 10 * 44100, label = "1", movable = true),
                        sampleRate = 44100,
                        onDelete = { deleted++ },
                        onDismiss = {}
                    )
                }
            }
            onNodeWithText("Verse 1 Marker").assertIsDisplayed()
            onNodeWithText("At 0:10").assertIsDisplayed()
            snapshot("marker-phone-sheet")
            onNodeWithText("Delete Marker").performClick()
            assertEquals(1, deleted)
        }
}
