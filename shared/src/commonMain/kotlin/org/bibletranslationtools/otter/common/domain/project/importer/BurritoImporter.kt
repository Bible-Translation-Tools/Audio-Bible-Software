package org.bibletranslationtools.otter.common.domain.project.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.domain.resourcecontainer.ImportResult
import org.bibletranslationtools.otter.common.domain.resourcecontainer.burrito.BurritoToResourceContainerConverter
import org.bibletranslationtools.otter.common.api.persistence.ITempFileProvider
import org.slf4j.LoggerFactory
import java.io.File
import org.bibletranslationtools.otter.common.api.persistence.IDirectoryProvider

class BurritoImporter(
    private val directoryProvider: IDirectoryProvider,
    private val converter: BurritoToResourceContainerConverter,
): IProjectImporter {

    private val logger = LoggerFactory.getLogger(this.javaClass)
    private var next: RCImporter? = null

    override suspend fun import(
        burrito: File,
        callback: ProjectImporterCallback?,
        options: ImportOptions?
    ): ImportResult = withContext(Dispatchers.IO) {
        callback?.onNotifyProgress(
            localizeKey = "converting_file",
            percent = 10.0
        )
        val tempRc = directoryProvider.createTempFile("${burrito.nameWithoutExtension}_converted_rc", ".zip")
        val converted = converter.convert(burrito, tempRc)
        if (!converted || !tempRc.exists()) {
            val cause = converter.lastConversionError
            if (cause != null) {
                logger.error("Burrito conversion failed for {}", burrito.absolutePath, cause)
            } else {
                logger.error("Burrito conversion failed for {} with no exception detail", burrito.absolutePath)
            }
            return@withContext ImportResult.FAILED
        }
        next?.import(tempRc, callback, options) ?: ImportResult.FAILED
    }

    fun setNext(next: RCImporter) {
        this.next = next
    }
}
