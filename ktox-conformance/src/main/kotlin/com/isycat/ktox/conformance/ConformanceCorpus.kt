package com.isycat.ktox.conformance

import java.io.File

/**
 * One program of the corpus: a Kotlin file declaring `fun probe(): String`, in a package of its own. [jvmAnswer] is what
 * the same file answers compiled by kotlinc and run on this JVM, so no backend is ever held to a hand-written value.
 */
class ConformanceProgram(
    /** The file's path under the corpus root, without `.kt`: `languageshapes10/UnaryOperators`. */
    val id: String,
    val source: File,
) {
    val text: String by lazy { source.readText() }

    val packageName: String by lazy {
        PACKAGE.find(text)?.groupValues?.get(1) ?: error("ktox conformance: $id declares no package")
    }

    /** What `probe()` answers on the JVM, or the exception it throws there. */
    val jvmAnswer: String by lazy {
        val facade = Class.forName("$packageName.${source.nameWithoutExtension}Kt")
        try {
            facade.getMethod("probe").invoke(null) as String
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw IllegalStateException("ktox conformance: $id throws on the JVM", e.targetException)
        }
    }

    override fun toString(): String = id

    private companion object {
        val PACKAGE = Regex("^package ([A-Za-z0-9_.]+)", RegexOption.MULTILINE)
    }
}

/**
 * The corpus every backend runs. Its root comes from `ktox.conformance.dir`, which each backend's test task sets to this
 * module's `src/main/kotlin/conformance`; the JVM answers come from this module's classes on the test classpath.
 */
object ConformanceCorpus {
    const val PROPERTY = "ktox.conformance.dir"

    val root: File by lazy {
        File(System.getProperty(PROPERTY) ?: error("ktox conformance: $PROPERTY is not set; the test task sets it"))
    }

    val programs: List<ConformanceProgram> by lazy {
        root
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { ConformanceProgram(it.relativeTo(root).invariantSeparatorsPath.removeSuffix(".kt"), it) }
            .sortedBy { it.id }
            .toList()
            .also { check(it.isNotEmpty()) { "ktox conformance: no programs under $root" } }
    }

    /**
     * How many test classes a backend splits the corpus into, each a class Gradle hands its own test JVM: one JVM
     * transpiling, running and comparing every program in turn was most of each backend's suite.
     */
    const val SHARDS = 4

    /**
     * The programs of shard [shard] of [SHARDS]: every SHARDS-th [block] of programs in the corpus's order, so each
     * holds programs of every kind. A backend that compiles programs together passes the size of what it compiles
     * together, and its blocks stay whole.
     */
    fun shard(
        shard: Int,
        block: Int = 1,
    ): List<ConformanceProgram> = programs.filterIndexed { i, _ -> (i / block) % SHARDS == shard }

    /**
     * The programs of [shard] (of [block]s) written under [dir], each in a directory of its own named by its id - two
     * programs' files may share a name - by program id. A backend parses a shard's files into ONE transpiler before it
     * transpiles any of them: the frontend then analyses the shard in one session, where a transpiler of each program's
     * own built the compiler's environment and read the standard library's declarations again for every program. Each
     * program is still transpiled alone, against its own file: every program is in a package of its own.
     */
    fun writeShard(
        shard: Int,
        block: Int,
        dir: File,
    ): Map<String, File> =
        shard(shard, block).associate { program ->
            program.id to File(dir, program.id + "/" + program.source.name).apply {
                parentFile.mkdirs()
                writeText(program.text)
            }
        }

    /** Which [block] of [program]'s in the corpus's order: what a backend compiling blocks together compiles it with. */
    fun blockOf(
        program: ConformanceProgram,
        block: Int,
    ): Int = programs.indexOf(program) / block

    /** Which shard [program] is in, for shards of [block]s. */
    fun shardOf(
        program: ConformanceProgram,
        block: Int = 1,
    ): Int = blockOf(program, block) % SHARDS

    /**
     * The classpath a backend transpiles a program against: the test JVM's, without this module's own classes. A
     * transpiler given none analyses against the process classpath, where every program's declarations would also be
     * there compiled, under the very names its source declares.
     */
    val transpilerClasspath: List<File> by lazy {
        // The standard library alone, as a program's own build has it: a program reads nothing else (the JDK comes as
        // the analysis's JDK home). The test JVM's whole classpath - the Kotlin compiler, JUnit, every backend - was
        // what each program's analysis opened and indexed, jar by jar, for every program: most of a program's time.
        System
            .getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it) }
            .filter { it.extension == "jar" && it.name.startsWith("kotlin-stdlib") }
            .also { check(it.isNotEmpty()) { "ktox conformance: no kotlin-stdlib jar on the test classpath" } }
    }
}
