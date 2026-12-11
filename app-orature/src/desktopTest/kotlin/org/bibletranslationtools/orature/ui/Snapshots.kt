package org.bibletranslationtools.orature.ui

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import java.io.File
import javax.imageio.ImageIO

/** Writes what the test has rendered to build/ui-snapshots/[name].png, to compare with Figma. */
@OptIn(ExperimentalTestApi::class)
internal fun DesktopComposeUiTest.snapshot(name: String) {
    waitForIdle()
    val file = File("build/ui-snapshots/$name.png").apply { parentFile.mkdirs() }
    ImageIO.write(captureToImage().toAwtImage(), "png", file)
}
