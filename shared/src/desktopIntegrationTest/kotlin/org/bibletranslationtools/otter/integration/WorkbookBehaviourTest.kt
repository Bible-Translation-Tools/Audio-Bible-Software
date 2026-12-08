package org.bibletranslationtools.otter.integration

import kotlinx.coroutines.runBlocking
import org.bibletranslationtools.otter.common.data.primitives.CheckingStatus
import org.bibletranslationtools.otter.common.data.primitives.Collection
import org.bibletranslationtools.otter.common.data.primitives.Content
import org.bibletranslationtools.otter.common.data.primitives.ContentType
import org.bibletranslationtools.otter.common.data.workbook.Chapter
import org.bibletranslationtools.otter.common.data.workbook.RechunkReceipt
import org.bibletranslationtools.otter.common.data.workbook.RejectReason
import org.bibletranslationtools.otter.common.data.workbook.SaveResult
import org.bibletranslationtools.otter.common.data.workbook.TakeCheckingState
import org.bibletranslationtools.otter.common.domain.model.UndoableChange
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the workbook must do. Each test drives the workbook as the screens do and checks both what a
 * reader sees once the change returns and what reached the database: a change is saved before it
 * returns, so nothing here waits for a background write.
 */
class WorkbookBehaviourTest {

    private lateinit var env: IntegrationEnvironment
    private lateinit var project: Collection

    @BeforeTest
    fun setUp() {
        env = IntegrationEnvironment.create()
        env.import("en_ulb.zip")
        val source = env.sourceEditions().single()
        project = env.createProject(env.sourceBook("jud", source.id), env.language("fr"), deriveProjectFromVerses = true)
    }

    @AfterTest
    fun tearDown() {
        env.close()
    }

    /** Two chunks covering Jude 1: verses 1-10 and 11-25. */
    private fun twoChunks() = listOf(
        Content(sort = 1, labelKey = "chunk", start = 1, end = 10, text = null, format = null, type = ContentType.TEXT, draftNumber = 0),
        Content(sort = 2, labelKey = "chunk", start = 11, end = 25, text = null, format = null, type = ContentType.TEXT, draftNumber = 0)
    )

    /** The verse ranges of [chapter]'s active layout, loading it if needed. */
    private suspend fun textRanges(chapter: Chapter) =
        chapter.chunksSuspend().filter { it.contentType == ContentType.TEXT }.map { it.start to it.end }

    @Test
    fun `recording a take saves it and selects it`() = runBlocking<Unit> {
        val workbook = env.workbook(project)
        val chunk = env.verseChunk(workbook, 1, 1)

        val take = chunk.audio.insertTake(env.newTake(project, 1, "new_v01_t1.wav")).saved()

        assertTrue(take in chunk.audio.getAllTakes(), "a recorded take is listed once it is saved")
        assertEquals(take, chunk.audio.getSelectedTake())
        val selected = assertNotNull(env.selectedTakeOn(project, 1, 1), "the selection was not saved")
        assertEquals(take.name, env.take(selected).filename)
    }

    @Test
    fun `selecting a take is visible at once and saved`() = runBlocking<Unit> {
        val first = env.addTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, first)
        val chunk = env.verseChunk(workbook, 1, 1)

        chunk.audio.selectTake(take).saved()

        assertEquals(take, chunk.audio.getSelectedTake(), "read back on the next line")
        assertEquals(first, env.selectedTakeOn(project, 1, 1), "the selection was not saved")
    }

    @Test
    fun `a take is only changed through the element it belongs to`() = runBlocking<Unit> {
        val verseOne = env.addTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, verseOne)
        val verseTwo = env.verseChunk(workbook, 1, 2)

        val result = verseTwo.audio.selectTake(take)

        assertIs<SaveResult.Failed>(result)

        assertNull(verseTwo.audio.getSelectedTake(), "a refused change still showed in memory")
        assertNull(env.selectedTakeOn(project, 1, 2), "another row's take was selected")
    }

    @Test
    fun `deleting the selected take deselects it at once and saves the delete`() = runBlocking<Unit> {
        val takeId = env.recordTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val chunk = env.verseChunk(workbook, 1, 1)
        assertEquals(take, chunk.audio.getSelectedTake(), "the selection loads with the chunk")

        chunk.audio.deleteTake(take).saved()

        assertNull(chunk.audio.getSelectedTake(), "read back on the next line")
        assertTrue(chunk.audio.take(take.id)!!.isDeleted())
        assertNotNull(env.take(takeId).deletedTs, "the delete was not saved")
        assertNull(env.selectedTakeOn(project, 1, 1), "the deselection was not saved")
    }

    @Test
    fun `approving a take saves its checking status`() = runBlocking<Unit> {
        val takeId = env.recordTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val chunk = env.verseChunk(workbook, 1, 1)
        val passed = env.db.checkingStatusDao.fetchId(CheckingStatus.PEER_EDIT)

        val approved = chunk.audio.setChecking(take, TakeCheckingState(CheckingStatus.PEER_EDIT, take.checksum())).saved()

        assertEquals(CheckingStatus.PEER_EDIT, approved.checking.status)
        assertEquals(CheckingStatus.PEER_EDIT, chunk.checkingStatus())
        assertEquals(passed, env.take(takeId).checkingFk, "the checking status was not saved")
        assertEquals(take.checksum(), env.take(takeId).checksum)
    }

    @Test
    fun `deleting a take keeps its checking status`() = runBlocking<Unit> {
        val takeId = env.recordTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val audio = env.verseChunk(workbook, 1, 1).audio
        val peerEdit = env.db.checkingStatusDao.fetchId(CheckingStatus.PEER_EDIT)

        audio.setChecking(take, TakeCheckingState(CheckingStatus.PEER_EDIT, take.checksum())).saved()
        audio.deleteTake(take).saved()

        assertNotNull(env.take(takeId).deletedTs, "the delete was not saved")
        assertEquals(peerEdit, env.take(takeId).checkingFk, "the saved checking status changed")
        assertEquals(CheckingStatus.PEER_EDIT, audio.take(take.id)?.checking?.status)
    }

    @Test
    fun `approving a deleted take keeps it deleted`() = runBlocking<Unit> {
        val takeId = env.recordTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val audio = env.verseChunk(workbook, 1, 1).audio
        val peerEdit = env.db.checkingStatusDao.fetchId(CheckingStatus.PEER_EDIT)

        audio.deleteTake(take).saved()
        val deleted = assertNotNull(audio.take(take.id))
        audio.setChecking(deleted, TakeCheckingState(CheckingStatus.PEER_EDIT, take.checksum())).saved()

        assertEquals(peerEdit, env.take(takeId).checkingFk, "the checking status was not saved")
        assertNotNull(env.take(takeId).deletedTs, "saving the checking status restored the take")
        assertTrue(audio.take(take.id)!!.isDeleted())
    }

    @Test
    fun `an undone delete survives the startup purge`() = runBlocking<Unit> {
        val takeId = env.addTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val audio = env.verseChunk(workbook, 1, 1).audio

        audio.deleteTake(take).saved()
        assertNotNull(env.take(takeId).deletedTs, "the delete was not saved")
        audio.restoreTake(take).saved()
        assertNull(env.take(takeId).deletedTs, "the undo was not saved")
        env.purgeDeletedTakesAsStartupDoes()

        assertNotNull(env.takeOrNull(takeId), "the restored take's row was purged")
        assertTrue(env.takeFile(takeId).exists(), "the restored take's audio was purged")
    }

    @Test
    fun `replacing a chapter's chunks gives readers the new layout`() = runBlocking<Unit> {
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)
        val before = chapter.chunkCount()
        assertTrue(before > 2, "the verse-by-verse project starts with one row per verse")

        chapter.rechunk(twoChunks()).saved()

        assertEquals(listOf(1 to 10, 11 to 25), textRanges(chapter))
        assertEquals(2, env.chunkCount(project, 1))
    }

    @Test
    fun `undoing a rechunk brings back the old chunks and their takes`() = runBlocking<Unit> {
        val takeId = env.recordTake(project, 1, 1)
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)
        val verses = textRanges(chapter)

        val receipt = chapter.rechunk(twoChunks()).saved()
        val newChunk = chapter.chunksSuspend().first { it.contentType == ContentType.TEXT }
        chapter.switchDraft(receipt.previous).saved()

        assertEquals(verses, textRanges(chapter), "the verse layout is back")
        val verse = env.verseChunk(workbook, 1, 1)
        assertEquals(env.take(takeId).filename, verse.audio.getSelectedTake()?.name, "the verse's take and selection are back")
        assertEquals(takeId, env.selectedTakeOn(project, 1, 1))
        assertTrue(env.takeFile(takeId).exists())
        assertEquals(0, env.chunkCount(project, 1), "the database's active layout is the verses again")

        val refused = newChunk.audio.insertTake(env.newTake(project, 1, "retired_t1.wav"))
        assertEquals(SaveResult.Rejected(RejectReason.RETIRED), refused, "a chunk of the undone layout still saved")

        env.closeWorkbook(workbook)
        val reopened = env.chapter(env.workbook(project), 1)
        assertEquals(verses, textRanges(reopened), "the undo did not reach the database")
    }

    @Test
    fun `undoing a chapter's first chunking leaves it with no chunks`() = runBlocking<Unit> {
        val source = env.sourceEditions().single()
        val unchunked = env.createProject(env.sourceBook("jud", source.id), env.language("es"))
        val chapter = env.chapter(env.workbook(unchunked), 1)
        assertEquals(0, chapter.chunkCount(), "a chapter not chunked yet has no chunks")

        val receipt = chapter.rechunk(twoChunks()).saved()
        chapter.switchDraft(receipt.previous).saved()
        assertEquals(emptyList(), textRanges(chapter), "the undo did not go back to no chunks")

        chapter.switchDraft(receipt.next).saved()
        assertEquals(listOf(1 to 10, 11 to 25), textRanges(chapter))
    }

    @Test
    fun `settling a rechunk retires the old layout's takes and startup deletes them`() = runBlocking<Unit> {
        val oldTake = env.addTake(project, 1, 1)
        val oldFile = env.takeFile(oldTake)
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)

        chapter.rechunk(twoChunks()).saved()
        assertNotNull(env.takeOrNull(oldTake), "a rechunk alone must stay undoable")
        assertTrue(oldFile.exists())
        val kept = chapter.chunksSuspend().first { it.contentType == ContentType.TEXT }.audio
            .insertTake(env.newTake(project, 1, "chunk_1_t1.wav")).saved()

        chapter.settle().saved()

        // Nothing is deleted while the app runs: the old layout's takes are marked deleted, so they
        // leave backups, and the rechunk can no longer be undone.
        assertNotNull(env.take(oldTake).deletedTs, "the old layout's take was not retired")
        assertTrue(oldFile.exists(), "the old layout's take audio went before the next startup")
        assertFalse(chapter.canUndo.value, "the rechunk could still be undone after it stuck")
        assertNull(env.take(env.db.takeDao.fetchAll().single { it.filename == kept.name }.id).deletedTs, "the active layout's take was retired")

        env.closeWorkbook(workbook)
        env.initializeTakesAsStartupDoes()

        assertNull(env.takeOrNull(oldTake), "the old layout's take row outlived the next startup")
        assertFalse(oldFile.exists(), "the old layout's take audio outlived the next startup")
        assertTrue(env.allDraftTextRows(project, 1).none { it.labelKey == "verse" }, "the old layout's rows outlived the next startup")
        assertTrue(env.db.takeDao.fetchAll().any { it.filename == kept.name }, "the active layout's take was deleted")
        assertTrue(kept.file.exists())
    }

    @Test
    fun `rechunking one project leaves another project's deleted takes alone`() = runBlocking<Unit> {
        val source = env.sourceEditions().single()
        val other = env.createProject(env.sourceBook("jud", source.id), env.language("es"), deriveProjectFromVerses = true)
        val pending = env.addTake(other, 1, 1, deleted = true)
        val pendingFile = env.takeFile(pending)
        val chapter = env.chapter(env.workbook(project), 1)

        chapter.rechunk(twoChunks()).saved()
        chapter.settle().saved()

        assertNotNull(env.takeOrNull(pending), "another project's undoable delete was purged")
        assertTrue(pendingFile.exists(), "another project's deleted take lost its audio")
    }

    @Test
    fun `startup settles a chapter left with an unsettled rechunk`() = runBlocking<Unit> {
        val oldTake = env.addTake(project, 1, 1)
        val oldFile = env.takeFile(oldTake)
        val workbook = env.workbook(project)
        env.chapter(workbook, 1).rechunk(twoChunks()).saved()
        env.closeWorkbook(workbook)
        assertNotNull(env.takeOrNull(oldTake), "nothing settled the rechunk before startup")

        env.initializeTakesAsStartupDoes()

        assertNull(env.takeOrNull(oldTake), "the old layout's take row survived startup")
        assertFalse(oldFile.exists(), "the old layout's take audio survived startup")
        assertTrue(env.allDraftTextRows(project, 1).none { it.labelKey == "verse" }, "the old layout's rows survived startup")
        val reopened = env.chapter(env.workbook(project), 1)
        assertEquals(listOf(1 to 10, 11 to 25), textRanges(reopened))
    }

    @Test
    fun `importing a backup after a settled rechunk keeps the backup's chunks`() = runBlocking<Unit> {
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)
        // Twice, so the active layout is not draft 2, the number a chunk file's rows come in under.
        chapter.rechunk(twoChunks()).saved()
        chapter.rechunk(twoChunks()).saved()
        env.writeChunkFile(workbook, 1, twoChunks().onEach { it.draftNumber = 2 })
        chapter.settle().saved()
        env.closeWorkbook(workbook)

        // Still the same session: startup has not cleared the chapter's layouts yet.
        env.import(env.backup(project))

        assertEquals(2, env.chunkCount(project, 1), "the imported chunks are hidden behind the old active layout")
        env.initializeTakesAsStartupDoes()
        assertEquals(2, env.chunkCount(project, 1), "startup deleted the imported chunks")
        assertEquals(listOf(1 to 10, 11 to 25), textRanges(env.chapter(env.workbook(project), 1)))
    }

    @Test
    fun `a closed workbook saves nothing`() = runBlocking<Unit> {
        val takeId = env.addTake(project, 1, 1)
        val workbook = env.workbook(project)
        val take = env.workbookTake(workbook, 1, 1, takeId)
        val chunk = env.verseChunk(workbook, 1, 1)

        env.closeWorkbook(workbook)
        val result = chunk.audio.selectTake(take)

        assertEquals(SaveResult.Rejected(RejectReason.CLOSED), result)
        assertNull(chunk.audio.getSelectedTake(), "a refused change still showed in memory")
        assertEquals(null, env.selectedTakeOn(project, 1, 1), "a change to a closed workbook was saved")
    }

    @Test
    fun `a closed workbook is never opened again`() = runBlocking<Unit> {
        val workbook = env.workbook(project)

        env.closeWorkbook(workbook)
        val reopened = env.workbook(project)

        assertNotSame(workbook, reopened, "the closed copy was handed out again")
        assertFalse(reopened.isClosed)
    }

    @Test
    fun `closing a closed copy again leaves the project's live copy open`() = runBlocking<Unit> {
        val stale = env.workbook(project)
        env.closeWorkbook(stale)
        val live = env.workbook(project)

        // As a screen that still held the old copy does when it opens the new one.
        env.closeWorkbook(stale)

        assertFalse(live.isClosed, "closing the old copy closed the live one")
        assertSame(live, env.workbook(project), "closing the old copy dropped the live one, and a second live copy was built")
    }

    @Test
    fun `a chunk from before a rechunk stays retired once the rechunk is undone`() = runBlocking<Unit> {
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)
        val before = env.verseChunk(workbook, 1, 1)

        val receipt = chapter.rechunk(twoChunks()).saved()
        chapter.switchDraft(receipt.previous).saved()
        val after = env.verseChunk(workbook, 1, 1)

        // Its layout is active again, but the chapter has newer objects for it: two live copies of
        // one chunk would each save beside the other.
        assertNotSame(before, after)
        val refused = before.audio.insertTake(env.newTake(project, 1, "stale_v01_t1.wav"))
        assertEquals(SaveResult.Rejected(RejectReason.RETIRED), refused)
        after.audio.insertTake(env.newTake(project, 1, "live_v01_t1.wav")).saved()
    }

    @Test
    fun `a settle that is not saved leaves the rechunk undoable`() = runBlocking<Unit> {
        val workbook = env.workbook(project)
        val chapter = env.chapter(workbook, 1)
        chapter.execute(RechunkOnce(chapter)).saved()
        env.closeWorkbook(workbook)

        assertEquals(SaveResult.Rejected(RejectReason.CLOSED), chapter.settle())

        assertTrue(chapter.canUndo.value, "the history ended though the old layout was not retired")
    }

    /** A rechunk to [twoChunks], as an undoable change, without the files a real one rebuilds. */
    private inner class RechunkOnce(private val chapter: Chapter) : UndoableChange {
        private var receipt: RechunkReceipt? = null
        override suspend fun execute(): SaveResult<Unit> = when (val r = chapter.rechunk(twoChunks())) {
            is SaveResult.Saved -> { receipt = r.value; SaveResult.Saved(Unit) }
            is SaveResult.Failed -> r
            is SaveResult.Rejected -> r
        }
        override suspend fun undo() = chapter.switchDraft(receipt!!.previous)
        override suspend fun redo() = chapter.switchDraft(receipt!!.next)
    }

    @Test
    fun `closing a project book closes its open workbook`() = runBlocking<Unit> {
        val workbook = env.workbook(project)

        env.closeOpenWorkbook(project.id)

        assertTrue(workbook.isClosed)
    }
}
