package org.bibletranslationtools.orature.services

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.bibletranslationtools.otter.common.data.workbook.RejectReason
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.shared.resources.Res
import org.bibletranslationtools.shared.resources.err_save_failed
import org.bibletranslationtools.shared.ui.failureMessage
import org.jetbrains.compose.resources.getString

/**
 * Tells the user when a workbook change they made was not saved. The screens' own error states
 * replace the whole screen, which is right for a project that failed to open but wrong for one
 * change that failed: the user's work must stay in front of them. So a failed save is shown the
 * way import results are, as a snackbar at the app root ([org.bibletranslationtools.orature.ui.OratureApp]).
 *
 * Registered as a Koin single.
 */
class OratureSaveMessages {

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Localized messages to show, one per failed save. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /**
     * Shows [result]'s failure, if it failed, and returns it unchanged. A saved result shows
     * nothing. A change refused because its project was closed or its chunks were replaced shows
     * that it was not saved: the user's work did not keep (a refused recording's file is deleted).
     * One refused because its take was never saved shows nothing: there is nothing to act on.
     */
    suspend fun <T> report(result: SaveResult<T>): SaveResult<T> {
        val message = result.failureMessage() ?: when ((result as? SaveResult.Rejected)?.reason) {
            RejectReason.CLOSED, RejectReason.RETIRED -> getString(Res.string.err_save_failed)
            RejectReason.UNSAVED, null -> null
        }
        message?.let { _messages.tryEmit(it) }
        return result
    }
}
