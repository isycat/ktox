package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * A library module's classpath carries its own classes dir, and beside it the symbol index its
 * PREVIOUS build wrote. Library indices outranked the module's own sources, so a declaration moved
 * since that build still resolved to its old file — in the build, and differently in dev (which
 * reads the index the build just rewrote). A module's own declarations resolve from its sources.
 */
class LuaOwnDeclarationsResolveFromSourcesTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-lua-own-declarations").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `a stale own symbol index on the classpath does not reroute a moved declaration`() {
        val staleOwnIndex =
            File(tempDir, "classes-with-stale-index").apply {
                File(this, "META-INF/ktox-lua-symbol-index.properties").apply {
                    parentFile.mkdirs()
                    writeText("stale.helper=stale/OldHelpers\n")
                }
            }
        val src = File(tempDir, "src/stale").apply { mkdirs() }
        File(src, "Tools.kt").writeText("package stale\n\nfun helper(): Int = 1\n")
        File(src, "User.kt").writeText("package stale\n\nfun use(): Int = helper() + 1\n")
        val out = File(tempDir, "out")

        KotlinToLuaWatchSession(
            classpath = listOf(staleOwnIndex),
            sourceDirs = listOf(File(tempDir, "src")),
            rootNamespace = "",
            skipRequirePackages = emptySet(),
            outDir = out,
            copyKtoxLib = true,
            scratchDir = File(tempDir, "scratch"),
        ).use { it.initialBuild() }

        val user = File(out, "stale/User.lua").readText()
        assertContains(user, "stale/Tools", message = "the caller must require the file that declares helper now:\n$user")
        assertFalse(user.contains("stale/OldHelpers"), "the stale index must not win:\n$user")
    }
}
