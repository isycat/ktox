package com.isycat.ktox.js

import com.isycat.ktox.js.gradle.TranspileKotlinToJsTask
import com.isycat.ktox.js.targets.v8.V8JsPlugin
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

class JsPluginClasspathWiringTest {
    @Test
    fun `kotlinToJs task classpath includes main output classes`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.plugins.apply(KotlinToJsPlugin::class.java)

        val mainSourceSet =
            project.extensions
                .getByType(SourceSetContainer::class.java)
                .getByName("main")
        val task = project.tasks.getByName("transpileKotlinToJs") as TranspileKotlinToJsTask

        val classpathPaths = task.classpath.files.map { it.absolutePath }.toSet()
        val outputClassPaths = mainSourceSet.output.classesDirs.files.map { it.absolutePath }.toSet()

        assertTrue(
            classpathPaths.containsAll(outputClassPaths),
            "transpileKotlinToJs classpath must include main source set output classes",
        )
    }

    @Test
    fun `kotlinToV8Js task classpath includes main output classes`() {
        val project = ProjectBuilder.builder().build()
        project.pluginManager.apply("java")
        project.plugins.apply(V8JsPlugin::class.java)

        val mainSourceSet =
            project.extensions
                .getByType(SourceSetContainer::class.java)
                .getByName("main")
        val task = project.tasks.getByName("transpileKotlinToV8Js") as TranspileKotlinToJsTask

        val classpathPaths = task.classpath.files.map { it.absolutePath }.toSet()
        val outputClassPaths = mainSourceSet.output.classesDirs.files.map { it.absolutePath }.toSet()

        assertTrue(
            classpathPaths.containsAll(outputClassPaths),
            "transpileKotlinToV8Js classpath must include main source set output classes",
        )
    }

    @Test
    fun `a project dependency's resources, where its transpiled sources are, are an input of the task and built before it`() {
        val root = ProjectBuilder.builder().build()
        val library =
            ProjectBuilder
                .builder()
                .withName("library")
                .withParent(root)
                .build()
        library.pluginManager.apply("java-library")
        val app =
            ProjectBuilder
                .builder()
                .withName("app")
                .withParent(root)
                .build()
        app.pluginManager.apply("java")
        app.plugins.apply(KotlinToJsPlugin::class.java)
        app.dependencies.add("implementation", library)

        val task = app.tasks.getByName("transpileKotlinToJs") as TranspileKotlinToJsTask

        assertTrue(
            library.layout.buildDirectory
                .dir("resources/main")
                .get()
                .asFile in task.dependencyResources.files,
            "the library's resources directory must be an input: ${task.dependencyResources.files}",
        )
        assertTrue(
            library.tasks.getByName("processResources") in task.taskDependencies.getDependencies(task),
            "the task that fills it must run first",
        )
    }
}
