package com.isycat.ktox.panorama

import java.io.File
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CompileDotaXmlKtsTaskTest {
    @Test
    fun `extractBundledSassExecutableDir parses executable-missing message`() {
        val providerDir =
            File(
                System.getProperty("java.io.tmpdir"),
                "de.larsgrefer.sass.embedded.connection.BundledPackageProvider/4.4.0/dart-sass/1.94.2/dart-sass",
            )
        val failure = RuntimeException("No (unique) executable file found in ${providerDir.absolutePath}")

        val extracted = CompileDotaXmlKtsTask.extractBundledSassExecutableDir(failure)

        assertNotNull(extracted)
        assertEquals(providerDir.absolutePath, extracted.absolutePath)
    }

    @Test
    fun `deleteBrokenBundledSassExecutableDir removes provider directory under temp`() {
        val providerDir =
            Files
                .createTempDirectory("sass-test")
                .resolve("de.larsgrefer.sass.embedded.connection.BundledPackageProvider/4.4.0/dart-sass/1.94.2/dart-sass")
                .createDirectories()
                .toFile()
        File(providerDir, "dart-sass.bat").writeText("echo test")

        val failure = RuntimeException("No (unique) executable file found in ${providerDir.absolutePath}")
        val removed = CompileDotaXmlKtsTask.deleteBrokenBundledSassExecutableDir(failure)

        assertTrue(removed)
        assertFalse(providerDir.exists())
    }

    @Test
    fun `deleteBrokenBundledSassExecutableDir does not delete non-temp path`() {
        val baseDir = File("build/test-sass").apply { mkdirs() }
        val providerDir =
            File(
                baseDir,
                "de.larsgrefer.sass.embedded.connection.BundledPackageProvider/4.4.0/dart-sass/1.94.2/dart-sass",
            ).apply { mkdirs() }
        File(providerDir, "dart-sass.bat").writeText("echo test")

        val failure = RuntimeException("No (unique) executable file found in ${providerDir.absolutePath}")
        val removed = CompileDotaXmlKtsTask.deleteBrokenBundledSassExecutableDir(failure)

        assertFalse(removed)
        assertTrue(providerDir.exists())
    }
}
