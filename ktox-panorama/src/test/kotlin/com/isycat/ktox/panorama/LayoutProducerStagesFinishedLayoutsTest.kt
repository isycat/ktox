package com.isycat.ktox.panorama

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #239: a layout producer left a HALF-FINISHED layout behind.
 *
 * `./gradlew :panorama:compileDotaXmlKts` on its own staged a hud.xml with ZERO script includes —
 * a HUD that loads and does nothing, every `onload` an undefined global — because the `<scripts>`
 * block was written by a SEPARATE downstream task. Any task graph that contains a layout producer
 * without that downstream task therefore stages (and, through ktox-dota's
 * `syncContentToDotaIncremental`, DEPLOYS) a scriptless layout.
 *
 * So the producer finishes what it stages: `layoutOutputDir` is the producer's own output, and the
 * `<scripts>` block is part of that output rather than a later touch-up. Ordering cannot substitute
 * for this — a finalizer is only ordered against the task it finalizes, so under
 * `org.gradle.parallel` (which pocket2 sets) a consumer that depends on the producer runs before it.
 */
class LayoutProducerStagesFinishedLayoutsTest {
    private lateinit var projectDir: File

    @BeforeTest
    fun setUp() {
        projectDir = Files.createTempDirectory("ktox-issue-239").toFile()
    }

    @AfterTest
    fun tearDown() {
        projectDir.deleteRecursively()
    }

    /**
     * Applies the plugin and stages a script set by hand. The DSL render side is deliberately
     * neutralised (`dslClasspath`/`scriptExtraClasspath` cleared): this pins layout COMPLETION, and
     * resolving the layout-DSL artifact needs a repository a synthetic project has no business
     * declaring.
     */
    private fun panoramaProject(): Project =
        ProjectBuilder
            .builder()
            .withProjectDir(projectDir)
            .build()
            .also { it.pluginManager.apply("com.isycat.ktox-panorama") }

    private fun Project.stageScript(
        name: String,
        body: String,
    ) {
        val scripts = extensions.getByType(KtoxPanoramaExtension::class.java).outputDirectory.get().asFile
        scripts.mkdirs()
        File(scripts, name).writeText(body)
    }

    private fun Project.layoutOut(): File =
        extensions
            .getByType(KtoxPanoramaExtension::class.java)
            .layoutOutputDir
            .get()
            .asFile
            .also { it.mkdirs() }

    private fun Project.layoutSrc(): File = File(projectDir, "src/main/layout").also { it.mkdirs() }

    private fun Task.runActions() {
        actions.forEach { it.execute(this) }
    }

    @Test
    fun `compileDotaXmlKts stages layouts that already carry the script includes`() {
        val project = panoramaProject()
        project.stageScript("hud_main.js", "class HudMain {}\n")
        val layoutOut = project.layoutOut()
        File(layoutOut, "hud.xml").writeText("<root>\n    <styles>\n    </styles>\n</root>\n")

        val compile = project.tasks.getByName("compileDotaXmlKts") as CompileDotaXmlKtsTask
        compile.sourceDir.set(project.layoutSrc())
        compile.dslClasspath.setFrom(emptyList<Any>())
        compile.scriptExtraClasspath.setFrom(emptyList<Any>())
        compile.runActions()

        val hud = File(layoutOut, "hud.xml").readText()
        assertTrue(
            hud.contains("scripts/custom_game/hud_main.js"),
            "compileDotaXmlKts must not leave a layout without its script includes:\n$hud",
        )
    }

    @Test
    fun `copyPanoramaLayout stages layouts that already carry the script includes`() {
        val project = panoramaProject()
        project.stageScript("hud_main.js", "class HudMain {}\n")
        File(project.layoutSrc(), "custom_loading_screen.xml").writeText("<root>\n</root>\n")

        val copy = project.tasks.getByName("copyPanoramaLayout")
        copy.runActions()

        val loading = File(project.layoutOut(), "custom_loading_screen.xml").readText()
        assertTrue(
            loading.contains("scripts/custom_game/hud_main.js"),
            "copyPanoramaLayout must not leave a layout without its script includes:\n$loading",
        )
    }

    /**
     * The set a producer injects is only complete once the transpile (and the raw-.js staging that
     * rides with it) has written it, so the producers depend on both. Without this the producer
     * would honestly finish a layout against a STALE script set — the same wrong file, quieter.
     */
    @Test
    fun `both layout producers depend on the script set they inject`() {
        val project = panoramaProject()
        // The Kotlin plugin is not on this module's test classpath, and the plugin references its
        // task by NAME (it may be applied later); resolving dependencies needs the name to exist.
        project.tasks.register("compileKotlin")

        for (name in listOf("compileDotaXmlKts", "copyPanoramaLayout")) {
            val task = project.tasks.getByName(name)
            val deps = task.taskDependencies.getDependencies(task).map { it.name }.toSet()
            assertTrue(
                "transpileKotlinToV8Js" in deps,
                "$name must run after the JS it injects is transpiled, got $deps",
            )
            assertTrue(
                "copyRawJs" in deps,
                "$name must run after raw .js is staged, got $deps",
            )
        }
    }
}
