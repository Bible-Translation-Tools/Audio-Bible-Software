package org.bibletranslationtools.otter.common.domain.project.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.wycliffeassociates.tstudio2rc.Tstudio2RcConverter
import java.io.File

class TstudioImporter(
    private val directoryProvider: ITempFileProvider
) : IProjectImporter {
    private var next: RCImporter? = null

    override suspend fun import(
        file: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): ImportResult = withContext(Dispatchers.IO) {
        callback?.onNotifyProgress(
            localizeKey = "converting_file",
            percent = 10.0
        )
        val rcFile = Tstudio2RcConverter.convertFileToRC(file, directoryProvider.tempDirectory)
        next?.import(rcFile, callback, options) ?: ImportResult.FAILED
    }

    fun setNext(next: RCImporter) {
        this.next = next
    }
}