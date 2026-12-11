package org.bibletranslationtools.bttrecorder2.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import org.bibletranslationtools.shared.ui.BusyLock
import org.koin.mp.KoinPlatform.getKoin

/**
 * While the app's [BusyLock] is held, nothing outside the running operation's own dialog lets the
 * user leave: back (Android's gesture and button, Escape on desktop) does nothing, and a transparent
 * layer over the whole window takes every click and key. Composed last in [App], so it sits
 * above the navigation host, the rail and any drawer, and its back handler wins over theirs.
 * Dialogs are windows of their own and stay usable above it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION") // BackHandler: its replacement, NavigationEventHandler, isn't in this project's desktop artifacts.
@Composable
fun BusyGuard() {
    val lock = remember { getKoin().get<BusyLock>() }
    val holds by lock.holds.collectAsState()
    if (holds == 0) return

    BackHandler(enabled = true) {}
    val focus = remember { FocusRequester() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { true }
    )
    // Takes focus from whatever had it, so keyboard shortcuts can't reach the screen beneath.
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
