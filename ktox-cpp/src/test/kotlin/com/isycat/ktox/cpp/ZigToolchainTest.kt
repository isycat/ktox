package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.toolchain.UnpackZigTask
import com.isycat.ktox.cpp.toolchain.ZigToolchain
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The compiler ktox's C++ checks run is the Zig release Gradle resolves: the one [ZigToolchain] pins, checked against its
 * published SHA-256 before anything is unpacked, from a zip on Windows and an xz tarball elsewhere.
 */
class ZigToolchainTest {
    @Test
    fun `the test JVM compiles with the Zig release ZigToolchain pins`() {
        assertEquals(ZigToolchain.VERSION, CppExecutionHarness.requiredProperty("ktox.zig.version"))
        assertEquals(
            ZigToolchain.PINNED_SHA256.getValue(ZigToolchain.platform),
            CppExecutionHarness.requiredProperty("ktox.zig.sha256"),
            "gradle/ktox-zig.gradle.kts and ZigToolchain pin different archives",
        )
        val toolchain = CppExecutionHarness.toolchain
        val (code, output) = toolchain.run(listOf(toolchain.driver.absolutePath, "version"), null, timeoutSeconds = 60)
        assertEquals(0, code, output)
        assertEquals(ZigToolchain.VERSION, output.trim())
    }

    @Test
    fun `a release with no pinned checksum is refused until one is set`() {
        val e = assertFailsWith<GradleException> { ZigToolchain.pinnedSha256("0.15.2") }
        assertTrue("ktoxZig" in e.message.orEmpty() && "0.15.2" in e.message.orEmpty(), e.message)
    }

    @Test
    fun `a zip release unpacks without its top-level directory`() {
        withTempDir { dir ->
            val archive = File(dir, "zig-test.zip")
            ZipOutputStream(archive.outputStream()).use { zip ->
                for ((name, bytes) in releaseEntries()) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            assertUnpacks(archive, File(dir, "toolchain"))
        }
    }

    @Test
    fun `an xz tarball release unpacks without its top-level directory`() {
        withTempDir { dir ->
            val archive = File(dir, "zig-test.tar.xz")
            XZOutputStream(archive.outputStream().buffered(), LZMA2Options()).use { out ->
                for ((name, bytes) in releaseEntries()) {
                    out.write(tarHeader(name, bytes.size))
                    out.write(bytes)
                    out.write(ByteArray((512 - bytes.size % 512) % 512))
                }
                out.write(ByteArray(1024))
            }
            assertUnpacks(archive, File(dir, "toolchain"))
        }
    }

    @Test
    fun `an archive whose SHA-256 is not the published one is not unpacked`() {
        withTempDir { dir ->
            val archive = File(dir, "zig-test.zip")
            ZipOutputStream(archive.outputStream()).use { zip ->
                for ((name, bytes) in releaseEntries()) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            val target = File(dir, "toolchain")
            val task = unpackTask(archive, "0".repeat(64), target)
            val e = assertFailsWith<GradleException> { task.unpack() }
            assertTrue("SHA-256" in e.message.orEmpty(), e.message)
            assertFalse(ZigToolchain.executable(target).exists(), "nothing may be unpacked from an archive that failed its checksum")
        }
    }

    private fun assertUnpacks(
        archive: File,
        target: File,
    ) {
        val task = unpackTask(archive, sha256Of(archive), target)
        task.unpack()
        assertTrue(ZigToolchain.executable(target).isFile, "the driver sits at the top of the toolchain directory")
        assertEquals("#pragma once\n", File(target, "lib/std.hpp").readText())
        assertFalse(File(target, TOP).exists(), "the archive's top-level directory is stripped")
        assertTrue(task.marker.get().asFile.isFile, "the unpack marker is written last")
    }

    private fun unpackTask(
        archive: File,
        sha256: String,
        target: File,
    ): UnpackZigTask {
        val project = ProjectBuilder.builder().build()
        return project.tasks.register("unpackZigTest", UnpackZigTask::class.java).get().apply {
            this.archive.from(archive)
            version.set("0.0.0")
            this.sha256.set(sha256)
            toolchainDirectory.set(target)
        }
    }

    private fun releaseEntries(): Map<String, ByteArray> =
        mapOf(
            "$TOP/${ZigToolchain.executable(File(".")).name}" to "driver".toByteArray(),
            "$TOP/lib/std.hpp" to "#pragma once\n".toByteArray(),
        )

    /** A POSIX ustar header for a regular file; the archive format Zig's non-Windows releases use. */
    private fun tarHeader(
        name: String,
        size: Int,
    ): ByteArray {
        val header = ByteArray(512)

        fun put(
            offset: Int,
            text: String,
        ) {
            text.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
        }
        put(0, name)
        put(100, "0000755")
        put(108, "0000000")
        put(116, "0000000")
        put(124, "%011o".format(size))
        put(136, "%011o".format(0))
        put(148, "        ")
        header[156] = '0'.code.toByte()
        put(257, "ustar")
        put(263, "00")
        val checksum = header.sumOf { it.toInt() and 0xff }
        put(148, "%06o".format(checksum))
        header[154] = 0
        header[155] = ' '.code.toByte()
        return header
    }

    private fun sha256Of(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("ktox-zig-unpack").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private companion object {
        const val TOP = "zig-test-platform-0.0.0"
    }
}
