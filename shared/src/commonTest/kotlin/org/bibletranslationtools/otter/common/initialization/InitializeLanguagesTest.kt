package org.bibletranslationtools.otter.common.initialization

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.api.io.IBundledContentSource
import org.bibletranslationtools.otter.common.api.persistence.repositories.IInstalledEntityRepository
import org.bibletranslationtools.otter.common.api.persistence.repositories.ILanguageRepository
import kotlin.test.Test
import kotlin.test.assertFailsWith

class InitializeLanguagesTest {

    private val langNames =
        """[{"pk":1,"lc":"en","ln":"English","ld":"ltr","gw":true,"ang":"English","lr":"Europe"}]"""

    private val installed = mockk<IInstalledEntityRepository>(relaxUnitFun = true)
    private val languages = mockk<ILanguageRepository> {
        coEvery { insertAll(any()) } returns listOf(1)
        coEvery { updateRegions(any()) } returns Unit
    }

    // Only the suspending read is stubbed, so a blocking read would fail the test.
    private val bundled = mockk<IBundledContentSource> {
        coEvery { read(LANGNAMES_PATH) } returns langNames.encodeToByteArray()
    }
    private val initializer = InitializeLanguages(installed, languages, mockk(), bundled)

    private fun installedVersion(version: Int?) {
        every { installed.getInstalledVersion(any()) } returns version
    }

    @Test
    fun `a fresh install imports the languages, then their regions, and records the version`() = runTest {
        installedVersion(null)

        initializer.exec {}

        coVerifyOrder {
            languages.insertAll(match { it.single().slug == "en" })
            languages.updateRegions(match { it.single().region == "Europe" })
        }
        verify(exactly = 1) { installed.install(initializer) }
    }

    @Test
    fun `version 1 only gets its regions updated`() = runTest {
        installedVersion(1)

        initializer.exec {}

        coVerify(exactly = 0) { languages.insertAll(any()) }
        coVerify(exactly = 1) { languages.updateRegions(any()) }
        verify(exactly = 1) { installed.install(initializer) }
    }

    @Test
    fun `the current version does nothing`() = runTest {
        installedVersion(initializer.version)

        initializer.exec {}

        coVerify(exactly = 0) { bundled.read(any()) }
        verify(exactly = 0) { installed.install(any()) }
    }

    @Test
    fun `a failed import fails the step and records nothing`() = runTest {
        installedVersion(null)
        coEvery { languages.insertAll(any()) } throws IllegalStateException("insert failed")

        assertFailsWith<IllegalStateException> { initializer.exec {} }

        verify(exactly = 0) { installed.install(any()) }
    }

    /**
     * Today's outcome, kept by the coroutine migration: the region update's failure is logged and
     * dropped (`Completable.blockingGet()` returns the error instead of throwing it), and the
     * version is recorded anyway. An earlier version of this test stubbed the Rx port to throw
     * while being called, which no repository does, and so claimed the step failed.
     */
    @Test
    fun `a failed region update is dropped and the version is still recorded`() = runTest {
        installedVersion(1)
        coEvery { languages.updateRegions(any()) } throws IllegalStateException("update failed")

        initializer.exec {}

        verify(exactly = 1) { installed.install(any()) }
    }
}
