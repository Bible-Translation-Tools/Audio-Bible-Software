package org.bibletranslationtools.bttrecorder2.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object SplashScreenRoute

@Serializable
object MainMenuRoute

@Serializable
object ProjectManagementRoute

@Serializable
data class BookListRoute(val groupId: String, val type: String)

@Serializable
object ProjectWizardRoute

@Serializable
object SettingsRoute

@Serializable
object ChapterListRoute

@Serializable
object UnitListRoute

@Serializable
data class RecorderRoute(
    val sourceId: Int,
    val targetId: Int,
    val chapterNumber: Int,
    /** The unit's sort, or null for the whole chapter. Not -1: that is the chapter title's sort. */
    val unitNumber: Int? = null
)

@Serializable
data class PlaybackRoute(
    val sourceId: Int,
    val targetId: Int,
    val chapterNumber: Int,
    /** The unit's sort, or null for the whole chapter. */
    val unitNumber: Int? = null,
    val takeNumber: Int? = null
)
