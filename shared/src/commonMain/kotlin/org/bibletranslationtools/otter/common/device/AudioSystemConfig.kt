package org.bibletranslationtools.otter.common.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.bibletranslationtools.shared.logging.logFailure

class AudioSystemConfig(
    private val scope: CoroutineScope,
    private val selector: AudioDeviceSelector,
    private val playerFactory: AudioPlayerConnectionFactory,
    private val recorderFactory: AudioRecorderConnectionFactory,
    private val hardwareProvider: AudioHardwareProvider // The platform bridge
) {
    fun start() {
        // 1. Observe Output Device Changes
        selector.activeOutputDevice
            .onEach { device ->
                if (device != null) {
                    // Ask the platform to create the specific hardware handle
                    val sink = hardwareProvider.createSink(device)
                    playerFactory.updateHardwareSink(sink)
                }
            }
            .launchIn(scope)

        // 2. Observe Input Device Changes
        selector.activeInputDevice
            .onEach { device ->
                if (device != null) {
                    try {
                        recorderFactory.updateHardwareSource(hardwareProvider.createSource(device))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logFailure(this@AudioSystemConfig, "switching the input device to ${device.name}", e)
                    }
                }
            }
            .launchIn(scope)
    }
}