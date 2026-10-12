package com.isycat.ktox.cpp

import com.isycat.ktox.conformance.ConformanceCorpus
import com.isycat.ktox.conformance.ConformanceProgram
import com.isycat.ktox.cpp.toolchain.ZigToolchain
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every program of the conformance corpus (ktox-conformance), transpiled to C++, compiled with the `zig c++` the build
 * supplies against ktox-lib.hpp and run, answers what the same Kotlin answers on the JVM. No expected value is written
 * by hand: the corpus module compiles each program, and [ConformanceProgram.jvmAnswer] runs it.
 *
 * `conformance/cpp-failing.txt` names the programs C++ does not answer yet, and may only shrink: a listed program must
 * still fail, and an unlisted one must pass.
 *
 * Each program's header lives in its package's namespace, so programs compile [BATCH] to an executable on a pool of
 * compilers; a batch that does not compile, or dies, is compiled and run one program at a time, so one program's failure
 * is only its own. A listed program compiles alone from the start, since most of them do not compile at all.
 */
abstract class CppConformanceTest(
    private val program: ConformanceProgram,
) {
    @Test
    fun `answers as the JVM answers`() {
        val expected = program.jvmAnswer
        val outcome = outcomesOf(ConformanceCorpus.shardOf(program, BATCH)).getValue(program.id)
        if (program.id in failing) {
            assertTrue(
                outcome.answer != expected,
                "${program.id} now answers as the JVM does: take it off conformance/cpp-failing.txt",
            )
            return
        }
        assertEquals(expected, outcome.answer, "${program.id} in C++:\n--- Kotlin:\n${program.text}\n--- C++:\n${outcome.cpp}")
    }

    private class Outcome(
        val answer: String,
        val cpp: String,
    )

    companion object {
        /** How many programs compile together; a shard holds whole blocks of them, so a program's batch-mates are its
         * neighbours in the corpus whichever shard runs it. */
        const val BATCH = 16

        private val failing: Set<String> by lazy {
            (CppConformanceTest::class.java.getResource("/conformance/cpp-failing.txt")?.readText() ?: "")
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }

        private val shardOutcomes = java.util.concurrent.ConcurrentHashMap<Int, Map<String, Outcome>>()

        /** Every program's outcome in [shard], computed at its first test. */
        private fun outcomesOf(shard: Int): Map<String, Outcome> =
            shardOutcomes.computeIfAbsent(shard) { outcomesFor(ConformanceCorpus.shard(it, BATCH)) }

        /**
         * The outcomes of [programs]: transpiled one by one, compiled and run a block of the corpus a batch, on the
         * compiler pool WHILE the shard is still transpiling (a block is handed over as soon as its programs are), the
         * one transpiler never shared. A LISTED program (cpp-failing.txt) compiles alone from the start: one that does
         * not compile failed its whole batch, which then compiled each of its sixteen programs alone - seventeen
         * compiles for the one expected failure, and most of the C++ stage.
         */
        private fun outcomesFor(programs: List<ConformanceProgram>): Map<String, Outcome> {
            val root = Files.createTempDirectory("ktox-cpp-conformance").toFile()
            Runtime.getRuntime().addShutdownHook(Thread { root.deleteRecursively() })
            val results = mutableMapOf<String, Outcome>()
            // One transpiler for the shard, every file of it parsed before the first is transpiled
            // ([ConformanceCorpus.writeShard]); each program is transpiled against its own file alone.
            val files = ConformanceCorpus.writeShard(ConformanceCorpus.shardOf(programs.first(), BATCH), BATCH, File(root, "sources"))
            // The compilers at once: the build's ktox.cpp.compilers (a shared machine runs two), else a quarter of the cores.
            val compilers = System.getProperty("ktox.cpp.compilers")?.toIntOrNull() ?: maxOf(2, Runtime.getRuntime().availableProcessors() / 4)
            val pool = Executors.newFixedThreadPool(maxOf(1, compilers))
            val futures = mutableListOf<java.util.concurrent.Future<Map<String, Outcome>>>()
            var batches = 0
            fun submit(batch: List<Pair<ConformanceProgram, String>>) {
                val dir = File(root, "batch${batches++}").apply { mkdirs() }
                futures += pool.submit(Callable { runBatch(dir, batch) })
            }
            val transpiler = KotlinToCppTranspiler(classpath = ConformanceCorpus.transpilerClasspath)
            // The emission check (core's KtoxEmissionCheck, on for every pin test) compiled each program's header alone
            // as it was emitted - a second compile of every program, inside the one transpiling thread, and most of
            // the C++ stage. The batch below compiles, links and RUNS every emission, and a batch that fails compiles
            // each program alone: the check this suite makes is the stronger one.
            val verifying = System.getProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY)
            System.setProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY, "false")
            try {
                for (file in files.values) transpiler.parseFile(file)
                var pending = mutableListOf<Pair<ConformanceProgram, String>>()
                var pendingBlock = -1
                for (program in programs) {
                    val cpp =
                        try {
                            val kt = files.getValue(program.id)
                            transpiler.transpile(kt, allSourceFiles = listOf(kt))
                        } catch (e: Exception) {
                            results[program.id] = Outcome("!! transpile: ${e.message?.lineSequence()?.firstOrNull()}", "")
                            continue
                        }
                    if (program.id in failing) {
                        submit(listOf(program to cpp))
                        continue
                    }
                    val block = ConformanceCorpus.blockOf(program, BATCH)
                    if (block != pendingBlock && pending.isNotEmpty()) {
                        submit(pending)
                        pending = mutableListOf()
                    }
                    pendingBlock = block
                    pending += program to cpp
                }
                if (pending.isNotEmpty()) submit(pending)
            } finally {
                if (verifying == null) System.clearProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY) else System.setProperty(com.isycat.ktox.core.KtoxEmissionCheck.PROPERTY, verifying)
                transpiler.close()
            }
            try {
                for (future in futures) results.putAll(future.get())
            } finally {
                pool.shutdownNow()
            }
            return results
        }

        private fun namespaceOf(program: ConformanceProgram): String =
            com.isycat.ktox.cpp.transpiler.CppFileTranspiler.cppNamespace(program.packageName)

        /** Compiles [batch] into one executable and runs it; a batch that fails runs each of its programs alone. */
        private fun runBatch(
            dir: File,
            batch: List<Pair<ConformanceProgram, String>>,
        ): Map<String, Outcome> {
            val together = compileAndRun(dir, batch)
            if (together != null && together.size == batch.size) return together
            return batch
                .mapIndexed { i, entry ->
                    val alone = File(dir, "alone$i").apply { mkdirs() }
                    val answer = compileAndRun(alone, listOf(entry))?.get(entry.first.id)?.answer ?: "!! ${lastLog[alone] ?: "no answer"}"
                    entry.first.id to Outcome(answer, entry.second)
                }.toMap()
        }

        private val lastLog = java.util.concurrent.ConcurrentHashMap<File, String>()

        /** The answers of [programs] compiled together into one executable in [dir], or null when it does not compile. */
        private fun compileAndRun(
            dir: File,
            programs: List<Pair<ConformanceProgram, String>>,
        ): Map<String, Outcome>? {
            val tc = CppExecutionHarness.toolchain
            val main =StringBuilder("#include <iostream>\n#include <exception>\n")
            programs.forEachIndexed { i, (_, cpp) ->
                File(dir, "Program$i.hpp").writeText(cpp)
                main.append("#include \"Program$i.hpp\"\n")
            }
            main.append("int main() {\n")
            programs.forEachIndexed { i, (program, _) ->
                main.append("    std::cout << \"\\n__ktox_begin $i\\n\" << std::flush;\n")
                main.append("    try { std::cout << ${namespaceOf(program)}::probe(); }\n")
                main.append("    catch (const std::exception& e) { std::cout << \"!! \" << e.what(); }\n")
                main.append("    catch (...) { std::cout << \"!! a non-std exception\"; }\n")
                main.append("    std::cout << \"\\n__ktox_end $i\\n\" << std::flush;\n")
            }
            main.append("    return 0;\n}\n")
            // What this batch compiled and ran to the last time its programs were emitted (CppRunCache).
            val (compileCode, compileError, runCode, printed) =
                CppRunCache.answer("conformance", listOf(main.toString()) + programs.map { it.second }) {
                    val mainCpp = File(dir, "main.cpp").apply { writeText(main.toString()) }
                    val exe = ZigToolchain.programFile(dir, "conformance")
                    // Precompiled at the first batch that compiles: a run every batch of which is remembered needs none.
                    val pch = CppExecutionHarness.precompiledRuntime
                    val (code, log) =
                        tc.run(
                            listOf(
                                tc.driver.absolutePath, "c++", "-std=c++20", "-include-pch", pch.absolutePath,
                                "-I", pch.parentFile.absolutePath, "-I", dir.absolutePath, mainCpp.absolutePath, "-o", exe.absolutePath,
                            ),
                            dir,
                            timeoutSeconds = 1800,
                        )
                    if (code != 0) {
                        listOf(code.toString(), log.lineSequence().firstOrNull { ": error:" in it } ?: log.take(2000), "", "")
                    } else {
                        val (exit, out) = tc.run(listOf(exe.absolutePath), dir, timeoutSeconds = 120)
                        listOf("0", "", exit.toString(), out)
                    }
                }
            if (compileCode != "0") {
                lastLog[dir] = "compile: $compileError"
                return null
            }
            // A Windows program's text-mode stdout writes each `\n` as `\r\n`.
            val output = printed.replace("\r\n", "\n")
            val answers = mutableMapOf<String, Outcome>()
            programs.forEachIndexed { i, (program, cpp) ->
                val begin = output.indexOf("\n__ktox_begin $i\n")
                val end = output.indexOf("\n__ktox_end $i\n")
                if (begin >= 0 && end > begin) {
                    answers[program.id] = Outcome(output.substring(begin + "\n__ktox_begin $i\n".length, end), cpp)
                }
            }
            if (answers.size < programs.size) lastLog[dir] = "exit $runCode: " + output.takeLast(2000)
            return answers
        }
    }
}

/** Shard 0 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class CppConformanceTest0(
    program: ConformanceProgram,
) : CppConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(0, BATCH).map { arrayOf<Any>(it) }
    }
}

/** Shard 1 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class CppConformanceTest1(
    program: ConformanceProgram,
) : CppConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(1, BATCH).map { arrayOf<Any>(it) }
    }
}

/** Shard 2 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class CppConformanceTest2(
    program: ConformanceProgram,
) : CppConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(2, BATCH).map { arrayOf<Any>(it) }
    }
}

/** Shard 3 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class CppConformanceTest3(
    program: ConformanceProgram,
) : CppConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(3, BATCH).map { arrayOf<Any>(it) }
    }
}
