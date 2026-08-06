package com.isycat.ktox.lua

import org.gradle.api.tasks.SourceSetContainer
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The generated-sources convention has to hold for the PROJECT, not for one task graph.
 *
 * `src/generated/kotlin` used to be registered inside the transpile task's configuration action, so
 * it only existed if something asked for that task. `syncAddon` does, and a consumer compiled that
 * way for months; `gradle :module:compileKotlin` on its own does not, and every generated declaration
 * became an "Unresolved reference" AT ITS USE SITES — nothing wrong in the generated files, nothing
 * changed in the consumer, and no mention of a source root anywhere in the output.
 *
 * NOTHING HERE MAY TOUCH THE TRANSPILE TASK. Asking for it by name configures it, which re-registers
 * the source root and hides exactly the bug these tests exist to catch — which is what the plugin
 * test next door does for the classpath, and why this one was missing.
 */
class GeneratedSourceRootTest {
    /**
     * A ProjectBuilder project is never evaluated on its own, and registration deliberately waits for
     * evaluation (apply-time plugin signals fire before `main` exists — see registerGeneratedSourceRoot).
     * A real build always evaluates before a compile task reads its sources, so these tests do too.
     */
    private fun evaluated(project: org.gradle.api.Project) =
        project.also { (it as org.gradle.api.internal.project.ProjectInternal).evaluate() }

    private fun projectWithLuaPlugin() =
        evaluated(
            ProjectBuilder.builder().build().also {
                it.pluginManager.apply("java")
                it.plugins.apply(KotlinToLuaPlugin::class.java)
            },
        )

    @Test
    fun `applying the plugin registers src generated kotlin as a source root`() {
        val project = projectWithLuaPlugin()
        val main =
            project.extensions
                .getByType(SourceSetContainer::class.java)
                .getByName("main")
        val expected = project.layout.projectDirectory.dir("src/generated/kotlin").asFile

        assertTrue(
            main.allSource.srcDirs.contains(expected),
            "src/generated/kotlin must be a source root from plugin-apply time, without any task " +
                "being configured — found: ${main.allSource.srcDirs}",
        )
    }

    @Test
    fun `the generated root is compiled, not merely handed to the transpiler`() {
        val project = projectWithLuaPlugin()
        val main =
            project.extensions
                .getByType(SourceSetContainer::class.java)
                .getByName("main")
        val expected = project.layout.projectDirectory.dir("src/generated/kotlin").asFile

        // The compile task's own inputs, which is where the consumer's failure actually lived: the
        // transpiler was never the problem, kotlinc not seeing the files was.
        assertTrue(
            main.java.srcDirs.contains(expected) ||
                (main.extensions.findByName("kotlin") as? org.gradle.api.file.SourceDirectorySet)
                    ?.srcDirs
                    ?.contains(expected) == true,
            "src/generated/kotlin must be in a source set kotlinc compiles",
        )
    }

    @Test
    fun `registers the root when this plugin is applied BEFORE the java plugin`() {
        // pocket2's real order: DotaAddonPlugin applies com.isycat.ktox.lua to the :lua project from
        // the ROOT's afterEvaluate, which runs before lua/build.gradle.kts applies kotlin("jvm").
        // A callback that fires when only the source set CONTAINER exists sees no `main` and silently
        // registers nothing — and the test above cannot catch it, because it applies java first.
        val project = ProjectBuilder.builder().build()
        project.plugins.apply(KotlinToLuaPlugin::class.java)
        project.pluginManager.apply("java")
        evaluated(project)

        val main =
            project.extensions
                .getByType(SourceSetContainer::class.java)
                .getByName("main")
        val expected = project.layout.projectDirectory.dir("src/generated/kotlin").asFile

        assertTrue(
            main.allSource.srcDirs.contains(expected),
            "the generated root must be registered whatever order the plugins are applied in — " +
                "found: ${main.allSource.srcDirs}",
        )
    }
}
