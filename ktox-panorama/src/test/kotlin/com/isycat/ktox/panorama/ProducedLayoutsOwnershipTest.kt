package com.isycat.ktox.panorama

import org.gradle.api.Task
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * compileDotaXmlKts and copyPanoramaLayout share one output directory. Ownership is RECORDED: the
 * compile task removes the layouts it produced before and no longer produces, never a file it did
 * not produce, and the copy sync preserves exactly the recorded ones — so a deleted plain layout's
 * copy goes, where a blanket preserve of every xml kept it forever.
 */
class ProducedLayoutsOwnershipTest {
    private lateinit var projectDir: File

    @BeforeTest
    fun setUp() {
        projectDir = Files.createTempDirectory("ktox-produced-layouts").toFile()
    }

    @AfterTest
    fun tearDown() {
        projectDir.deleteRecursively()
    }

    private fun Task.runActions() = actions.forEach { it.execute(this) }

    @Test
    fun `the compile task removes only layouts it produced and no longer produces`() {
        val project = ProjectBuilder.builder().withProjectDir(projectDir).build().also { it.pluginManager.apply("com.isycat.ktox-panorama") }
        val ext = project.extensions.getByType(KtoxPanoramaExtension::class.java)
        val out = ext.layoutOutputDir.get().asFile.apply { mkdirs() }
        val src = File(projectDir, "src/main/layout").apply { mkdirs() }
        val compile = project.tasks.getByName("compileDotaXmlKts") as CompileDotaXmlKtsTask
        compile.sourceDir.set(src)
        compile.dslClasspath.setFrom(emptyList<Any>())
        compile.scriptExtraClasspath.setFrom(emptyList<Any>())
        val manifest = compile.producedLayoutsManifest.get().asFile

        val removedView = File(out, "old_view.xml").apply { writeText("<root/>") }
        val foreign = File(out, "hud.xml").apply { writeText("<root/>") }
        PanoramaLayoutRenderer.writeProducedLayouts(manifest, listOf("old_view.xml"))

        compile.runActions()

        assertFalse(removedView.exists(), "a view the task produced before and no longer produces is removed")
        assertTrue(foreign.exists(), "a layout the task never produced is not its to remove")
        assertEquals(emptySet(), PanoramaLayoutRenderer.readProducedLayouts(manifest))
    }

    @Test
    fun `the copy sync preserves exactly the compile task's layouts`() {
        val project = ProjectBuilder.builder().withProjectDir(projectDir).build().also { it.pluginManager.apply("com.isycat.ktox-panorama") }
        val ext = project.extensions.getByType(KtoxPanoramaExtension::class.java)
        val out = ext.layoutOutputDir.get().asFile.apply { mkdirs() }
        val src = File(projectDir, "src/main/layout").apply { mkdirs() }
        File(src, "loading.xml").writeText("<root/>")
        val compile = project.tasks.getByName("compileDotaXmlKts") as CompileDotaXmlKtsTask
        PanoramaLayoutRenderer.writeProducedLayouts(compile.producedLayoutsManifest.get().asFile, listOf("hud.xml"))
        val produced = File(out, "hud.xml").apply { writeText("<root/>") }
        val deletedSourceCopy = File(out, "removed.xml").apply { writeText("<root/>") }

        project.tasks.getByName("copyPanoramaLayout").runActions()

        assertTrue(File(out, "loading.xml").isFile, "the asset is copied")
        assertTrue(produced.isFile, "the compile task's layout survives the sync")
        assertFalse(deletedSourceCopy.exists(), "a deleted plain layout's copy is gone")
    }

    @Test
    fun `with no record yet the copy sync removes no layout`() {
        val project = ProjectBuilder.builder().withProjectDir(projectDir).build().also { it.pluginManager.apply("com.isycat.ktox-panorama") }
        val ext = project.extensions.getByType(KtoxPanoramaExtension::class.java)
        val out = ext.layoutOutputDir.get().asFile.apply { mkdirs() }
        File(projectDir, "src/main/layout").apply { mkdirs() }.let { File(it, "loading.xml").writeText("<root/>") }
        val rendered = File(out, "hud.xml").apply { writeText("<root/>") }

        project.tasks.getByName("copyPanoramaLayout").runActions()

        assertTrue(rendered.isFile, "without compileDotaXmlKts's record an xml could be its output, so it stays")
    }
}
