package com.isycat.ktox.lua.gradle

import com.isycat.ktox.core.gradle.KtoxResidentWorkers
import com.isycat.ktox.core.gradle.KtoxTranspileWork
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A transpile in a loader kept from another transpile ([KtoxResidentWorkers]) is the transpile a new loader does: the
 * loader is reused only while everything its classes came from is unchanged, by one transpile at a time, and holds
 * nothing of the programs before.
 */
class ResidentTranspilerTest {
    private val scratch: File = Files.createTempDirectory("ktox-resident").toFile()
    private val project = ProjectBuilder.builder().withProjectDir(File(scratch, "project").apply { mkdirs() }).build()

    /** This JVM's classpath, its directories as jars: what a plugin's worker classpath is made of. */
    private val workerClasspath: List<File> by lazy {
        System.getProperty("java.class.path").split(File.pathSeparator).map(::File).filter(File::exists).mapIndexed { i, entry ->
            if (entry.isDirectory) File(scratch, "worker/$i.jar").also { jar(entry, it) } else entry
        }
    }

    @AfterTest
    fun clean() {
        scratch.deleteRecursively()
    }

    /** Answers its loader's identity, or fails as [TranspileLuaWorkParameters.rootNamespace] says. */
    class LoaderProbe : KtoxTranspileWork<TranspileLuaWorkParameters> {
        override fun execute(parameters: TranspileLuaWorkParameters) {
            check(Thread.currentThread().contextClassLoader === javaClass.classLoader) { "the context loader is another" }
            when (parameters.rootNamespace.get()) {
                "exception" -> throw IllegalStateException("refused")
                "error" -> throw StackOverflowError("exhausted")
            }
            parameters.outputDirectory.get().asFile.resolve("loader").writeText("${System.identityHashCode(javaClass.classLoader)}")
            if (parameters.rootNamespace.get() == "wait") meeting(parameters).awaitBoth()
        }

        private fun meeting(parameters: TranspileLuaWorkParameters) = Meeting(File(parameters.temporaryDirPath.get()))
    }

    /** Two works in two loaders share no object to meet on: each leaves a file and waits for the other's. */
    class Meeting(
        private val dir: File,
    ) {
        fun awaitBoth() {
            Files.createTempFile(dir.toPath(), "here", "")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (dir.list().orEmpty().size < 2) {
                check(System.nanoTime() < deadline) { "the other work never started" }
                Thread.sleep(5)
            }
        }
    }

    /** The size of every map, collection and thread-local value a class of ktox holds in a static field. */
    class StaticStateProbe : KtoxTranspileWork<TranspileLuaWorkParameters> {
        override fun execute(parameters: TranspileLuaWorkParameters) {
            val loader = javaClass.classLoader as java.net.URLClassLoader
            val sizes = sortedMapOf<String, Int>()
            for (jar in loader.urLs.map { File(it.toURI()) }) {
                val names =
                    JarFile(jar).use { open ->
                        open.entries().asSequence().map { it.name }.toList()
                    }.filter { it.endsWith(".class") && (it.startsWith("com/isycat/ktox/core/") || it.startsWith("com/isycat/ktox/lua/")) }
                for (name in names) {
                    val type = Class.forName(name.removeSuffix(".class").replace('/', '.'), false, loader)
                    // This test's own classes answer nothing about ktox's.
                    if (type.name.contains("Test")) continue
                    for (field in type.declaredFields) {
                        if (!Modifier.isStatic(field.modifiers) || field.type.isPrimitive) continue
                        // The runtime's own functions, read from ktox's jar once: a program has no part in them.
                        if (field.name == "parsedFunctions") continue
                        field.isAccessible = true
                        sizeOf(field.get(null))?.let { sizes["${type.name}.${field.name}"] = it }
                    }
                }
            }
            parameters.outputDirectory.get().asFile.resolve("statics").writeText(sizes.entries.joinToString("\n"))
        }

        private fun sizeOf(value: Any?): Int? =
            when (value) {
                is Map<*, *> -> value.size
                is Collection<*> -> value.size
                is ThreadLocal<*> -> value.get()?.let { sizeOf(it) ?: 1 } ?: 0
                else -> null
            }
    }

    @Test
    fun `transpiles one after another share a loader`() {
        assertEquals(loaderOf(workerClasspath), loaderOf(workerClasspath))
    }

    @Test
    fun `transpiles at the same time have a loader each`() {
        val meeting = File(scratch, "meeting").apply { mkdirs() }
        val done = CountDownLatch(2)
        val loaders = java.util.Collections.synchronizedSet(HashSet<String>())
        val out = List(2) { File(scratch, "together$it").apply { mkdirs() } }
        val parameters = out.map { parameters(workerClasspath, it, namespace = "wait").apply { temporaryDirPath.set(meeting.path) } }
        parameters.forEachIndexed { i, p ->
            thread {
                try {
                    run(LoaderProbe::class.java, p)
                    loaders += out[i].resolve("loader").readText()
                } finally {
                    done.countDown()
                }
            }
        }
        assertTrue(done.await(120, TimeUnit.SECONDS))
        assertEquals(2, loaders.size)
    }

    @Test
    fun `a rebuilt worker jar is a new loader over the new jar`() {
        val probe = File(scratch, "probe.jar")
        jar(mapOf("version.txt" to "one".toByteArray()), probe)
        val classpath = workerClasspath + probe
        val first = loaderOf(classpath)
        jar(mapOf("version.txt" to "second".toByteArray()), probe)
        assertNotEquals(first, loaderOf(classpath))
        assertTrue(probe.delete(), "the loader holds the jar itself open")
    }

    @Test
    fun `another ktox property is another loader`() {
        val first = loaderOf(workerClasspath)
        System.setProperty("ktox.residentTranspilerTest", "true")
        try {
            assertNotEquals(first, loaderOf(workerClasspath))
        } finally {
            System.clearProperty("ktox.residentTranspilerTest")
        }
    }

    @Test
    fun `a directory on the classpath is read anew by every transpile`() {
        val classpath = workerClasspath + File(scratch, "classes").apply { mkdirs() }
        assertNotEquals(loaderOf(classpath), loaderOf(classpath))
    }

    @Test
    fun `a refused program leaves the loader in use, and an error does not`() {
        val first = loaderOf(workerClasspath)
        val refused = assertFailsWith<IllegalStateException> { loaderOf(workerClasspath, namespace = "exception") }
        assertEquals("refused", refused.message)
        assertEquals(first, loaderOf(workerClasspath))
        assertFailsWith<StackOverflowError> { loaderOf(workerClasspath, namespace = "error") }
        assertNotEquals(first, loaderOf(workerClasspath))
    }

    @Test
    fun `a transpile leaves nothing of its program in the loader`() {
        val out = File(scratch, "statics").apply { mkdirs() }

        fun statics(): String {
            run(StaticStateProbe::class.java, parameters(workerClasspath, out))
            return out.resolve("statics").readText()
        }
        // The first look initializes the classes, which fills what they declare.
        statics()
        val before = statics()
        assertTrue("com.isycat.ktox.core.AnnotationUtilKt.existsOnClasspathCache=0" in before.lines(), before)
        val program = File(scratch, "program").apply { mkdirs() }
        program.resolve("Greeter.kt").writeText(
            """
            package demo
            import kotlin.math.abs
            enum class Tone { WARM, COOL }
            @JvmInline value class Name(val text: String)
            class Greeter(private val names: List<Name>) {
                fun greet(tone: Tone): String = names.map { it.text }.filter { abs(it.length) > 1 }.joinToString { "${'$'}tone ${'$'}it" }
            }
            """.trimIndent(),
        )
        val loader = loaderOf(workerClasspath)
        val lua = transpile(program, emptyList())
        assertTrue("Greeter" in lua, lua)
        assertEquals(loader, loaderOf(workerClasspath))
        assertEquals(before, statics())
    }

    @Test
    fun `a library rebuilt in place is read as it now is`() {
        val library = File(scratch, "library.jar")
        val program = File(scratch, "program").apply { mkdirs() }
        program.resolve("Uses.kt").writeText("package demo\n\nfun uses(): String = lib.describe()\n")
        val loader = loaderOf(workerClasspath)
        val answers =
            listOf("fetchDescription", "readDescription").map { native ->
                compileLibrary(native, library)
                transpile(program, listOf(library)).also {
                    assertTrue(native in it, "The library's function is $native:\n$it")
                }
            }
        assertNotEquals(answers[0], answers[1])
        assertEquals(loader, loaderOf(workerClasspath))
    }

    /** Compiles `lib.describe`, whose lua name is [native], into the jar [to]. */
    private fun compileLibrary(
        native: String,
        to: File,
    ) {
        val source = File(scratch, "Lib.kt")
        source.writeText("package lib\n\n@com.isycat.ktox.annotations.NativeName(\"$native\")\nfun describe(): String = \"\"\n")
        val classes = File(scratch, "lib-$native")
        val exit =
            org.jetbrains.kotlin.cli.jvm.K2JVMCompiler().exec(
                System.err,
                "-no-stdlib", "-no-reflect", "-nowarn",
                "-classpath", System.getProperty("java.class.path"),
                "-d", classes.path,
                source.path,
            )
        assertEquals(org.jetbrains.kotlin.cli.common.ExitCode.OK, exit)
        jar(classes, to)
    }

    private fun transpile(
        sources: File,
        libraries: List<File>,
    ): String {
        val out = Files.createTempDirectory(scratch.toPath(), "lua").toFile()
        val parameters = parameters(workerClasspath, out)
        parameters.sourceDirectories.from(sources)
        parameters.allSourceFiles.from(sources.listFiles())
        parameters.classpath.from(libraries, workerClasspath.filter { it.name.startsWith("kotlin-stdlib") })
        run(TranspileLuaWork::class.java, parameters)
        return sources.list().orEmpty().joinToString("\n") { out.walk().single { lua -> lua.name == it.removeSuffix("kt") + "lua" }.readText() }
    }

    private fun loaderOf(
        classpath: List<File>,
        namespace: String = "",
    ): String {
        val out = File(scratch, "loader").apply { mkdirs() }
        run(LoaderProbe::class.java, parameters(classpath, out, namespace))
        return out.resolve("loader").readText()
    }

    private fun run(
        work: Class<out KtoxTranspileWork<TranspileLuaWorkParameters>>,
        parameters: TranspileLuaWorkParameters,
    ) = KtoxResidentWorkers.run(parameters.workerClasspath.files, work.name, TranspileLuaWorkParameters::class.java, parameters)

    private fun parameters(
        classpath: List<File>,
        out: File,
        namespace: String = "",
    ): TranspileLuaWorkParameters =
        project.objects.newInstance(TranspileLuaWorkParameters::class.java).apply {
            workerClasspath.from(classpath)
            incremental.set(false)
            outputDirectory.set(out)
            rootNamespace.set(namespace)
            copyKtoxLib.set(false)
            treatAllAsLibrarySource.set(false)
            failOnUnsupported.set(true)
            languageId.set("lua")
            outputFileExtension.set("lua")
            temporaryDirPath.set(File(scratch, "tmp").path)
            writeMappingsYaml.set(false)
            emitLuaLsAnnotations.set(false)
            luaVersion.set("LUA_5_1")
        }

    private fun jar(
        dir: File,
        to: File,
    ) = jar(dir.walk().filter(File::isFile).associate { it.relativeTo(dir).invariantSeparatorsPath to it.readBytes() }, to)

    private fun jar(
        entries: Map<String, ByteArray>,
        to: File,
    ) {
        to.parentFile.mkdirs()
        JarOutputStream(to.outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(JarEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
    }
}
