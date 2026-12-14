package org.bibletranslationtools.otter.common.initialization

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bibletranslationtools.otter.common.api.persistence.config.Initializable
import org.bibletranslationtools.otter.common.api.persistence.repositories.IEditionFingerprintRepository
import org.bibletranslationtools.otter.common.data.ProgressStatus
import org.bibletranslationtools.otter.common.domain.project.importer.EditionFingerprinter
import org.bibletranslationtools.otter.common.persistence.database.dao.DaoProvider
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Fingerprints every installed source that has no fingerprint yet: sources imported before schema
 * v15 added them. Runs each launch, and does nothing once every source has one.
 *
 * A source that can't be read is logged and skipped, so it is tried again next launch; it never
 * fails initialization.
 */
class BackfillEditionFingerprints(
    private val daoProvider: DaoProvider,
    private val fingerprintRepository: IEditionFingerprintRepository,
    private val fingerprinter: EditionFingerprinter
) : Initializable {

    private val logger = LoggerFactory.getLogger(BackfillEditionFingerprints::class.java)

    override suspend fun exec(onProgress: (ProgressStatus) -> Unit) {
        withContext(Dispatchers.IO) {
            for (id in fingerprintRepository.sourcesWithoutFingerprint()) {
                val source = daoProvider.resourceMetadataDao.fetchById(id) ?: continue
                // Saving is inside too: two rows holding the same content (a source merged in place and
                // imported again) share a fingerprint, which the edition index refuses for the second.
                runCatching {
                    val fingerprint = fingerprinter.fingerprint(File(source.path))
                    fingerprintRepository.save(id, fingerprint)
                    fingerprint
                }
                    .onFailure { if (it is CancellationException) throw it }
                    .onSuccess { logger.info("Fingerprinted source ${source.identifier} v${source.version} (${it.detectedVersification})") }
                    .onFailure { logger.error("Could not fingerprint source ${source.identifier} at ${source.path}", it) }
            }
        }
    }
}
