package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.toolchain.ZigToolchain
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * Compile-and-run contract harness for emitted C++ — this backend's twin of the LuaJ and V8
 * runtime suites. Golden tests pin what the emitter WRITES; only executing the output pins what
 * it MEANS, and the lazy-memo defects this harness was built for answered wrong values with
 * exit 0.
 *
 * The compiler is the Zig release Gradle supplies the test JVM (gradle/ktox-zig.gradle.kts), the
 * same `zig c++` the checkCppOutput and compileCpp tasks run. A test JVM without it fails; the
 * suite never skips.
 */
object CppExecutionHarness {
    /** A probe a test asserts on: its Kotlin (trimmed), the answer it expects, and the C++ written above the emission. */
    data class Probe(
        val source: String,
        val expected: String,
        val prelude: String,
    )

    private val collecting = ThreadLocal<MutableList<Probe>?>()

    /** The probes [block]'s test methods assert on (each [assertProbe] records its probe and asserts nothing). */
    fun collect(block: () -> Unit): List<Probe> {
        val probes = mutableListOf<Probe>()
        collecting.set(probes)
        try {
            block()
        } finally {
            collecting.set(null)
        }
        return probes.distinct()
    }

    /** What the batch answered for a probe; only an answer equal to the expected one is kept. */
    private val answered = java.util.concurrent.ConcurrentHashMap<Probe, String>()

    /** The probe a test asserted on in the collect pass, by its source and prelude: what it expected then. */
    private val firstSeen = java.util.concurrent.ConcurrentHashMap<String, Probe>()

    private val PACKAGE_LINE = Regex("^\\s*package\\s+([\\w.]+)", RegexOption.MULTILINE)

    /**
     * Transpiles [probes] with one transpiler, compiles them into one executable - each probe in a package of its own
     * (`ktoxprobe<i>`) unless its Kotlin names one - runs it once, and keeps every answer that is the expected one
     * ([answered]); [assertProbe] then passes those without a compile of their own. A probe whose package another probe
     * of the batch shares, a batch that does not compile, and a probe whose batch answer differs are left to the alone
     * path, whose log and emission a failure needs. [CppRunCache] keeps the batch's answers as it keeps every other.
     */
    fun answerBatch(
        label: String,
        probes: List<Probe>,
    ) {
        if (probes.size < 2) return
        val tc = toolchain
        val dir = Files.createTempDirectory("ktox-cpp-probes").toFile()
        try {
            val transpiler = KotlinToCppTranspiler(classpath = probeClasspath)
            val emitted = mutableListOf<Triple<Probe, String, String>>()
            // The emission check (core's KtoxEmissionCheck) would compile each probe's header alone as it is emitted,
            // a second per probe; the batch compiles, links and runs them, and a probe it cannot answer compiles alone
            // with the check on.
            val verifying = System.getProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY)
            System.setProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY, "false")
            try {
                probes.forEachIndexed { i, probe ->
                    val own = PACKAGE_LINE.find(probe.source)?.groupValues?.get(1)
                    val source = if (own == null) "package ktoxprobe$i" + System.lineSeparator() + System.lineSeparator() + probe.source else probe.source
                    val namespace = com.isycat.ktox.cpp.transpiler.CppFileTranspiler.cppNamespace(own ?: "ktoxprobe$i")
                    val kt = File(dir, "Probe$i.kt").apply { writeText(source) }
                    val cpp =
                        try {
                            transpiler.transpile(kt, allSourceFiles = listOf(kt))
                        } catch (e: Exception) {
                            return@forEachIndexed
                        }
                    emitted += Triple(probe, namespace, if (probe.prelude.isBlank()) cpp else probe.prelude.trimIndent() + System.lineSeparator() + cpp)
                }
            } finally {
                if (verifying == null) {
                    System.clearProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY)
                } else {
                    System.setProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY, verifying)
                }
                transpiler.close()
            }
            // Two probes of one namespace define one `probe()`: neither joins the batch.
            val shared = emitted.groupBy { it.second }.filterValues { it.size > 1 }.keys
            val batch = emitted.filter { it.second !in shared }
            if (batch.size < 2) return
            val main = StringBuilder()
            main.append("#include <iostream>").append(System.lineSeparator()).append("#include <exception>").append(System.lineSeparator())
            batch.forEachIndexed { i, _ -> main.append("#include \"Probe$i.hpp\"").append(System.lineSeparator()) }
            main.append("int main() {").append(System.lineSeparator())
            batch.forEachIndexed { i, (_, namespace, _) ->
                main.append("    std::cout << \"\\n__ktox_begin $i\\n\" << std::flush;").append(System.lineSeparator())
                main.append("    try { std::cout << $namespace::probe(); }").append(System.lineSeparator())
                main.append("    catch (const std::exception& e) { std::cout << \"!! \" << e.what(); }").append(System.lineSeparator())
                main.append("    catch (...) { std::cout << \"!! a non-std exception\"; }").append(System.lineSeparator())
                main.append("    std::cout << \"\\n__ktox_end $i\\n\" << std::flush;").append(System.lineSeparator())
            }
            main.append("    return 0;").append(System.lineSeparator()).append("}").append(System.lineSeparator())
            val (compileCode, compileLog, _, printed) =
                CppRunCache.answer("probebatch", listOf(main.toString()) + batch.map { it.third }) {
                    batch.forEachIndexed { i, (_, _, cpp) -> File(dir, "Probe$i.hpp").writeText(cpp) }
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main.toString()) }
                    val exe = ZigToolchain.programFile(dir, "probes")
                    val pch = precompiledRuntime
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                            "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                        )
                    val (code, log) = tc.run(command, dir, timeoutSeconds = 1800)
                    if (code != 0) {
                        listOf(code.toString(), CppRunCache.capped(log), "", "")
                    } else {
                        val (exit, out) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 120)
                        listOf("0", "", exit.toString(), out)
                    }
                }
            if (compileCode != "0") {
                System.err.println(
                    "ktox: the probe batch of $label does not compile, so its probes compile alone: " +
                        (compileLog.lineSequence().firstOrNull { ": error:" in it } ?: compileLog.take(300)),
                )
                return
            }
            val output = printed.replace("\r\n", "\n")
            batch.forEachIndexed { i, (probe, _, _) ->
                val begin = output.indexOf("\n__ktox_begin $i\n")
                val end = output.indexOf("\n__ktox_end $i\n")
                if (begin < 0 || end <= begin) return@forEachIndexed
                val answer = output.substring(begin + "\n__ktox_begin $i\n".length, end).trim()
                if (answer == probe.expected) answered[probe] = answer
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * The classpath a probe transpiles against: the standard library, ktox's annotations (a probe binding what the host
     * declares names them) and the build's own class directories (a probe importing a host class this module's tests
     * declare, `com.isycat.ktox.cpp.EngineOrder`), as the conformance corpus takes the standard library alone. A
     * transpiler given none analyses against the test JVM's whole classpath - forty-odd jars the frontend opens and
     * indexes at its first use in each test JVM.
     */
    private val probeClasspath: List<File> by lazy {
        System
            .getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .map { File(it) }
            .filter { it.isDirectory || (it.extension == "jar" && (it.name.startsWith("kotlin-stdlib") || it.name.startsWith("ktox-annotations"))) }
            .also { check(it.any { file -> file.name.startsWith("kotlin-stdlib") }) { "ktox: no kotlin-stdlib jar on the test classpath" } }
    }

    val toolchain: CppOutputChecker.Toolchain by lazy {
        CppOutputChecker.Toolchain(File(requiredProperty("ktox.zig.dir")), File(requiredProperty("ktox.zig.cache")))
    }

    /** ktox-lib.hpp from the test classpath, precompiled beside itself once per test JVM: `-include-pch` it with `-I` its directory. */
    val precompiledRuntime: File by lazy {
        val dir = Files.createTempDirectory("ktox-cpp-pch").toFile()
        Runtime.getRuntime().addShutdownHook(Thread { dir.deleteRecursively() })
        val runtime = File(dir, "ktox-lib.hpp")
        val resource = CppExecutionHarness::class.java.getResourceAsStream("/ktox-lib.hpp") ?: error("ktox-lib.hpp is not on the test classpath")
        resource.use { runtime.writeBytes(it.readBytes()) }
        val pch = File(dir, "ktox-lib.hpp.pch")
        val tc = toolchain
        val (code, log) =
            tc.run(
                listOf(tc.driver.absolutePath, "c++", "-x", "c++-header", "-std=c++20", runtime.absolutePath, "-o", pch.absolutePath),
                dir,
                timeoutSeconds = 900,
            )
        check(code == 0) { "ktox: ktox-lib.hpp does not precompile:${System.lineSeparator()}$log" }
        pch
    }

    /** A system property gradle/ktox-zig.gradle.kts sets on the test JVM. */
    fun requiredProperty(name: String): String =
        checkNotNull(System.getProperty(name)) { "ktox: the test JVM has no `$name`; gradle/ktox-zig.gradle.kts supplies it" }

    /**
     * Transpiles each of [files] (a file name to its Kotlin) against all of them, includes every emitted header into one
     * translation unit, as a program's build includes them, compiles it against ktox-lib.hpp, runs it, and asserts that
     * [printed] (a C++ expression over the files' functions, `demo::first() + demo::second()`) printed [expected]. A
     * program's files of one package share their namespace there, which a one-file probe never shows.
     */
    fun assertProgram(
        files: Map<String, String>,
        printed: String,
        expected: String,
    ) {
        val tc = toolchain
        val dir = Files.createTempDirectory("ktox-cpp-exec").toFile()
        try {
            val sources = files.map { (name, text) -> File(dir, name).apply { writeText(text.trimIndent()) } }
            val transpiler = KotlinToCppTranspiler(classpath = probeClasspath)
            val headers =
                try {
                    sources.map { kt -> kt.nameWithoutExtension + ".hpp" to transpiler.transpile(kt, allSourceFiles = sources) }
                } finally {
                    transpiler.close()
                }
            val main =
                headers.joinToString("") { (name, _) -> "#include \"$name\"\n" } +
                    "#include <iostream>\nint main() {\n    std::cout << $printed;\n    return 0;\n}\n"
            val emitted = headers.joinToString("\n") { (name, cpp) -> "--- $name ---\n$cpp" }
            val (compileCode, compileLog, runCode, runOut) =
                CppRunCache.answer("program", listOf(main) + headers.map { it.second }) {
                    headers.forEach { (name, cpp) -> File(dir, name).writeText(cpp) }
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main) }
                    val exe = ZigToolchain.programFile(dir, "program")
                    val pch = precompiledRuntime
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                            "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                        )
                    val (code, log) = tc.run(command, dir, timeoutSeconds = 900)
                    if (code != 0) {
                        listOf(code.toString(), CppRunCache.capped(log), "", "")
                    } else {
                        val (exit, printed) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
                        listOf("0", "", exit.toString(), printed)
                    }
                }
            assertEquals("0", compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n$emitted")
            assertEquals(expected, runOut.trim(), "$printed under ${tc.label} (exit $runCode):\n$emitted")
            assertEquals("0", runCode, "$printed exited non-zero under ${tc.label}:\n$runOut")
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Transpiles [source], compiles it against ktox-lib.hpp, runs it, and asserts that
     * `probe()` printed [expected]. The compile log and the emitted header ride along in every
     * failure message — a wrong value with no emission in sight is undiagnosable.
     *
     * [prelude] is C++ written ABOVE the emitted code, for a probe whose Kotlin binds something the host declares: a
     * `@NativeName` enum's constants are the host's, and the emitted code reads them by name.
     */
    fun assertProbe(
        source: String,
        expected: String,
        prelude: String = "",
    ) {
        val key = source.trimIndent() + "\u0000" + prelude
        // Collecting (CppProbeBatch's first pass): the probe is recorded, and nothing is asserted. What the test
        // expected THEN is what it expects: a method runs twice under the runner, and a twin that keeps state across
        // calls (an object's counter) answers its first run's value only once.
        collecting.get()?.let {
            val probe = Probe(source.trimIndent(), expected, prelude)
            firstSeen.putIfAbsent(key, probe)
            it += probe
            return
        }
        val probe = firstSeen[key] ?: Probe(source.trimIndent(), expected, prelude)
        // Answered by the class's batch with what the test expects: the pass needs no compile of its own.
        if (answered[probe] == probe.expected) return
        val tc = toolchain
        val dir = Files.createTempDirectory("ktox-cpp-exec").toFile()
        try {
            val transpiler = KotlinToCppTranspiler(classpath = probeClasspath)
            val cpp =
                try {
                    val kt = File(dir, "Test.kt").apply { writeText(source.trimIndent()) }
                    transpiler.transpile(kt, allSourceFiles = listOf(kt))
                } finally {
                    transpiler.close()
                }
            val snippet = if (prelude.isBlank()) cpp else prelude.trimIndent() + "\n" + cpp
            // The same main-generation shape as CompileCppTask, printing the probe's answer.
            val main =
                """
                |#include <iostream>
                |#include "Snippet.hpp"
                |int main() {
                |    std::cout << probe();
                |    return 0;
                |}
                |
                """.trimMargin()
            // What this program compiled and ran to the last time it was emitted (CppRunCache).
            val (compileCode, compileLog, runCode, runOut) =
                CppRunCache.answer("probe", listOf(snippet, main)) {
                    File(dir, "Snippet.hpp").writeText(snippet)
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main) }
                    val exe = ZigToolchain.programFile(dir, "probe")
                    // Against ktox-lib.hpp precompiled once per test JVM, as the emission check compiles: the header
                    // was most of each compile. The first compile under a fresh cache builds libc++ and the C runtime.
                    val pch = precompiledRuntime
                    val command =
                        listOf(
                            tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                            "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                        )
                    val (code, log) = tc.run(command, dir, timeoutSeconds = 900)
                    if (code != 0) {
                        listOf(code.toString(), CppRunCache.capped(log), "", "")
                    } else {
                        val (exit, printed) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 60)
                        listOf("0", "", exit.toString(), printed)
                    }
                }
            assertEquals("0", compileCode, "C++ compile failed (${tc.label}):\n$compileLog\n--- Snippet.hpp ---\n$cpp")
            // Expected-correct output only, never a specific wrong value: the defects this suite
            // pins dereference an empty std::optional, and what THAT answers is the runtime's whim.
            assertEquals(probe.expected, runOut.trim(), "probe() under ${tc.label} (exit $runCode):\n--- Snippet.hpp ---\n$cpp")
            assertEquals("0", runCode, "probe() exited non-zero under ${tc.label}:\n$runOut")
        } finally {
            dir.deleteRecursively()
        }
    }
}
