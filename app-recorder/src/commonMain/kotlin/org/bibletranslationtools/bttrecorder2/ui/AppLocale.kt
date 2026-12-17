package org.bibletranslationtools.bttrecorder2.ui

import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

/** A UI language the app ships strings for, named in that language. */
data class UiLanguage(val tag: String, val endonym: String)

/**
 * The app's UI language. A null or blank tag means the operating system's language.
 * This is the only code that changes the JVM default locale.
 */
object AppLocale {
    /**
     * Every UI language with strings in shared/src/commonMain/composeResources: English is the
     * base `values` folder, each other tag has a `values-<tag>` folder.
     * TranslationCompletenessTest checks those folders against this list.
     */
    val supported: List<UiLanguage> = listOf(
        UiLanguage("en", "English"),
        UiLanguage("ar", "العربية"),
        UiLanguage("es", "Español"),
        UiLanguage("fr", "Français"),
        UiLanguage("id", "Bahasa Indonesia"),
        UiLanguage("my", "မြန်မာ"),
        UiLanguage("pt", "Português"),
        UiLanguage("ru", "Русский"),
        UiLanguage("sw", "Kiswahili"),
        UiLanguage("te", "తెలుగు"),
        UiLanguage("vi", "Tiếng Việt"),
        UiLanguage("zh", "中文")
    )

    /** Read before this object can override the default, so "System default" can restore it. */
    private val systemLocale: Locale = Locale.getDefault()

    private val rtlLanguages = setOf("ar", "he", "iw", "fa", "ur", "ps", "sd", "yi", "dv")

    fun apply(tag: String?) {
        Locale.setDefault(localeFor(tag))
    }

    fun layoutDirection(tag: String?): LayoutDirection =
        if (localeFor(tag).language in rtlLanguages) LayoutDirection.Rtl else LayoutDirection.Ltr

    private fun localeFor(tag: String?): Locale =
        if (tag.isNullOrBlank()) systemLocale else Locale.forLanguageTag(tag)
}
