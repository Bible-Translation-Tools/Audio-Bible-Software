package org.bibletranslationtools.bttrecorder2.ui

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.fail

/**
 * The gate for translators: each language in [AppLocale.supported] has a strings.xml with every
 * English key, no others, and the same format placeholders. Run it with
 * `./gradlew :app-recorder:desktopTest --tests '*TranslationCompletenessTest*'`.
 */
class TranslationCompletenessTest {

    private val resourcesDir: File = run {
        // Gradle sets the working directory to the project dir; walk up as a fallback.
        var dir = File(".").absoluteFile
        while (dir.parentFile != null && !File(dir, "shared/src/commonMain/composeResources").isDirectory) {
            dir = dir.parentFile
        }
        File(dir, "shared/src/commonMain/composeResources")
    }

    private val english = parse(File(resourcesDir, "values/strings.xml"))

    @Test
    fun everySupportedLanguageTranslatesEveryString() {
        val problems = AppLocale.supported.filter { it.tag != "en" }.mapNotNull { language ->
            val file = File(resourcesDir, "values-${language.tag}/strings.xml")
            if (!file.isFile) {
                "${language.tag}: no values-${language.tag}/strings.xml (${english.size} strings to translate)"
            } else {
                problemsIn(parse(file)).takeIf { it.isNotEmpty() }
                    ?.joinToString("\n", prefix = "${language.tag}:\n") { "  $it" }
            }
        }
        if (problems.isNotEmpty()) fail("Translations are incomplete.\n" + problems.joinToString("\n"))
    }

    @Test
    fun everyTranslationFolderIsASupportedLanguage() {
        val supported = AppLocale.supported.map { it.tag }.toSet()
        val unlisted = resourcesDir.listFiles().orEmpty()
            .filter { it.name.startsWith("values-") && File(it, "strings.xml").isFile }
            .map { it.name.removePrefix("values-") }
            .filter { it !in supported }
        if (unlisted.isNotEmpty()) fail("Not in AppLocale.supported, so no one can pick them: $unlisted")
    }

    private fun problemsIn(translated: Map<String, Entry>): List<String> {
        val missing = english.keys.filter { key -> translated[key]?.isBlank() ?: true }
        val extra = translated.keys - english.keys
        val wrongPlaceholders = english.mapNotNull { (key, base) ->
            val entry = translated[key] ?: return@mapNotNull null
            if (entry.isBlank() || placeholdersMatch(base, entry)) null else key
        }
        return listOfNotNull(
            missing.takeIf { it.isNotEmpty() }?.let { "missing ${it.size}: ${abbreviate(it)}" },
            extra.takeIf { it.isNotEmpty() }?.let { "not in English (delete): ${abbreviate(it.toList())}" },
            wrongPlaceholders.takeIf { it.isNotEmpty() }?.let { "placeholders differ from English: ${abbreviate(it)}" }
        )
    }

    private fun abbreviate(keys: List<String>): String =
        if (keys.size <= 30) keys.joinToString() else keys.take(30).joinToString() + ", … ${keys.size - 30} more"

    /**
     * A string keeps exactly the English placeholders. A plural's "other" form does too, while
     * its other forms may drop some (Arabic "one" is often written without the number).
     */
    private fun placeholdersMatch(base: Entry, translated: Entry): Boolean = when {
        base is Entry.Text && translated is Entry.Text ->
            placeholders(base.value) == placeholders(translated.value)
        base is Entry.Plural && translated is Entry.Plural -> {
            val other = placeholders(base.forms["other"].orEmpty())
            placeholders(translated.forms["other"].orEmpty()) == other &&
                translated.forms.values.all { form -> other.containsAll(placeholders(form)) }
        }
        else -> false
    }

    private fun placeholders(text: String): List<String> =
        PLACEHOLDER.findAll(text).map { it.value }.filter { it != "%%" }.sorted().toList()

    private sealed interface Entry {
        fun isBlank(): Boolean

        data class Text(val value: String) : Entry {
            override fun isBlank() = value.isBlank()
        }

        data class Plural(val forms: Map<String, String>) : Entry {
            override fun isBlank() = forms.isEmpty() || forms.values.any { it.isBlank() }
        }
    }

    private fun parse(file: File): Map<String, Entry> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val children = root.childNodes
        return (0 until children.length).mapNotNull { children.item(it) as? Element }.associate { element ->
            val name = element.getAttribute("name")
            name to when (element.tagName) {
                "string" -> Entry.Text(element.textContent)
                "plurals" -> {
                    val items = element.getElementsByTagName("item")
                    Entry.Plural(
                        (0 until items.length).map { items.item(it) as Element }
                            .associate { it.getAttribute("quantity") to it.textContent }
                    )
                }
                else -> error("${file.path}: unsupported <${element.tagName} name=\"$name\">")
            }
        }
    }

    private companion object {
        val PLACEHOLDER = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")
    }
}
