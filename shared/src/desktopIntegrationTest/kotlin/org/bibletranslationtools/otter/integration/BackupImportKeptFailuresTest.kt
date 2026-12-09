package org.bibletranslationtools.otter.integration

import org.bibletranslationtools.otter.common.api.persistence.repositories.IContentRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.primitives.ProjectMode
import org.bibletranslationtools.otter.common.data.workbook.Translation
import org.bibletranslationtools.otter.common.persistence.repositories.ContentRepository
import org.bibletranslationtools.otter.common.persistence.repositories.LanguageRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.dsl.module
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Failures a backup import drops today, pinned when the importer moved from Rx to coroutines: each
 * fails a write the import doesn't check, and the import still succeeds. Whether they should is a
 * separate decision; these tests keep the behaviour from changing by accident.
 */
class BackupImportKeptFailuresTest {

    private var env: IntegrationEnvironment? = null

    /** Inserts let through before the rest fail. */
    @Volatile private var insertTranslationsAllowed = Int.MAX_VALUE
    @Volatile private var insertTranslationCalls = 0
    @Volatile private var failUpdateTranslation = false
    /** Completed when a failing timestamp write was tried: it isn't waited for by the import. */
    private val updateTranslationFailed = CompletableDeferred<Unit>()
    @Volatile private var failDeleteForCollection = false
    @Volatile private var deleteForCollectionFailures = 0

    private val failing = module {
        single<ILanguageRepository> {
            val real = get<LanguageRepository>()
            object : ILanguageRepository by real {
                override suspend fun insertTranslation(translation: Translation): Int {
                    if (++insertTranslationCalls > insertTranslationsAllowed) error("insertTranslation failed")
                    return real.insertTranslation(translation)
                }

                override suspend fun updateTranslation(translation: Translation) {
                    if (failUpdateTranslation) {
                        updateTranslationFailed.complete(Unit)
                        error("updateTranslation failed")
                    }
                    real.updateTranslation(translation)
                }
            }
        }
        single<IContentRepository> {
            val real = get<ContentRepository>()
            object : IContentRepository by real {
                override suspend fun deleteForCollection(chapterCollection: Collection, typeFilter: ContentType?) {
                    if (failDeleteForCollection) {
                        deleteForCollectionFailures++
                        error("deleteForCollection failed")
                    }
                    real.deleteForCollection(chapterCollection, typeFilter)
                }
            }
        }
    }

    @AfterTest
    fun tearDown() {
        env?.close()
        env = null
    }

    /**
     * A French Acts project, recorded on 19:41, and its backup. Its verses are derived whatever the
     * mode, so the take has a verse to go on.
     */
    private fun setup(mode: ProjectMode): Triple<IntegrationEnvironment, Collection, File> {
        val environment = IntegrationEnvironment.create(failing).also { env = it }
        environment.import("en_ulb.zip")
        val project = environment.createProject(
            environment.sourceBook("act", environment.sourceEditions().single().id), environment.language("fr"),
            mode = mode, deriveProjectFromVerses = true
        )
        environment.recordTake(project, sort = 19, verse = 41)
        return Triple(environment, project, environment.backup(project))
    }

    @Test
    fun `a backup still imports when its translation can't be saved`() {
        val (environment, _, backup) = setup(ProjectMode.NARRATION)
        // Creating the project's books saves the translation first; the importer then saves it
        // again for itself, and that is the save that fails.
        insertTranslationCalls = 0
        insertTranslationsAllowed = 1

        environment.import(backup)

        // The import's own SUCCESS check is in environment.import.
        assertEquals(2, insertTranslationCalls, "the importer's own save was tried and failed")
    }

    @Test
    fun `a backup still imports when its translation's timestamp can't be saved`() {
        val (environment, _, backup) = setup(ProjectMode.NARRATION)
        failUpdateTranslation = true

        environment.import(backup)

        runBlocking { withTimeout(10_000) { updateTranslationFailed.await() } }
    }

    @Test
    fun `a backup still imports when a chapter without takes can't be reset`() {
        val (environment, _, backup) = setup(ProjectMode.TRANSLATION)
        failDeleteForCollection = true

        environment.import(backup)

        assertTrue(
            deleteForCollectionFailures > 1,
            "the reset was tried on more than one chapter: a failure doesn't stop the next one"
        )
    }
}
