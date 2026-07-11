package com.isycat.ktox.panorama

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #28: emitted `class X extends Y` RUNS at include time, so a base class
 * sorting after its subclass was a ReferenceError. Scripts now order by the extends-dependency
 * graph; unconstrained files keep the runtime-helpers-first + name order.
 */
class PanoramaScriptInjectorOrderTest {
    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-injector-order-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `base classes include before their subclasses regardless of name order`() {
        // Alphabetically `aa_sub.js` sorts FIRST — the dependency graph must override that.
        File(tempDir, "aa_sub.js").writeText("class SubFrame extends BaseView {\n}\n")
        File(tempDir, "zz_base.js").writeText("class BaseView {\n}\n")
        File(tempDir, "mm_free.js").writeText("function helper() {}\n")

        val block = PanoramaScriptInjector.scriptsBlock(tempDir)
        val baseIdx = block.indexOf("zz_base.js")
        val subIdx = block.indexOf("aa_sub.js")
        assertTrue(baseIdx in 0 until subIdx, "base must include before its subclass:\n$block")
        assertTrue(block.contains("mm_free.js"), "unconstrained files still include:\n$block")
    }

    @Test
    fun `runtime helpers keep first position`() {
        File(tempDir, "PanoramaPanel.js").writeText("class PanoramaPanel {\n}\n")
        File(tempDir, "aa_view.js").writeText("class View extends PanoramaPanel {\n}\n")

        val block = PanoramaScriptInjector.scriptsBlock(tempDir)
        val libIdx = block.indexOf("PanoramaPanel.js")
        val viewIdx = block.indexOf("aa_view.js")
        assertTrue(libIdx in 0 until viewIdx, "runtime helper stays first:\n$block")
    }

    @Test
    fun `re-injection is byte-identical, keeping the block's indentation`() {
        File(tempDir, "app.js").writeText("function main() {}\n")
        val block = PanoramaScriptInjector.scriptsBlock(tempDir)

        val once = PanoramaScriptInjector.injectInto("<root>\n    <Panel />\n</root>\n", block)
        val twice = PanoramaScriptInjector.injectInto(once, block)
        assertTrue(once.contains("    <scripts>"), "block stays indented:\n$once")
        assertTrue(once == twice, "second injection must change nothing:\nfirst:\n$once\nsecond:\n$twice")
    }

    @Test
    fun `an extends cycle degrades to seed order without hanging`() {
        File(tempDir, "a.js").writeText("class A extends B {\n}\n")
        File(tempDir, "b.js").writeText("class B extends A {\n}\n")

        val block = PanoramaScriptInjector.scriptsBlock(tempDir)
        assertTrue(block.contains("a.js") && block.contains("b.js"), "both scripts include:\n$block")
    }
}
