package org.bibletranslationtools.otter.common.initialization

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.bibletranslationtools.otter.common.api.persistence.repositories.ITakeRepository
import org.bibletranslationtools.otter.common.data.workbook.ChapterId
import org.bibletranslationtools.otter.common.data.workbook.WorkbookStore
import kotlin.test.Test
import kotlin.test.assertFailsWith

class InitializeTakeRepositoryTest {

    private val takes = mockk<ITakeRepository>(relaxUnitFun = true)
    private val store = mockk<WorkbookStore>(relaxUnitFun = true) {
        coEvery { chaptersWithDrafts() } returns emptyList()
    }
    private val initializer = InitializeTakeRepository(takes, store)

    @Test
    fun `removes takes whose files are gone, then the expired ones`() = runTest {
        initializer.exec {}

        coVerifyOrder {
            takes.removeNonExistentTakesSuspend()
            takes.deleteExpiredTakesSuspend()
        }
    }

    @Test
    fun `an unsettled rechunk's old layouts are deleted before the take cleanup`() = runTest {
        coEvery { store.chaptersWithDrafts() } returns listOf(ChapterId(3))

        initializer.exec {}

        coVerifyOrder {
            store.deleteInactiveDrafts(ChapterId(3))
            takes.removeNonExistentTakesSuspend()
            takes.deleteExpiredTakesSuspend()
        }
    }

    @Test
    fun `a failure in the first step fails the initializer and skips the second`() = runTest {
        coEvery { takes.removeNonExistentTakesSuspend() } throws IllegalStateException("database is locked")

        assertFailsWith<IllegalStateException> { initializer.exec {} }

        coVerify(exactly = 0) { takes.deleteExpiredTakesSuspend(any()) }
    }
}
