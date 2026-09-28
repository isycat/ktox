package com.isycat.ktox.js

import com.isycat.ktox.conformance.ConformanceCorpus
import com.isycat.ktox.conformance.ConformanceProgram
import com.isycat.ktox.js.engine.V8Engine
import org.junit.AfterClass
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Every program of the conformance corpus (ktox-conformance), transpiled for panorama and run on the V8 the build supplies
 * (the version Valve's Panorama runs) after the runtime a panorama page loads, answers what the same Kotlin answers on the
 * JVM. No expected value is written by hand: the corpus module compiles each program, and [ConformanceProgram.jvmAnswer]
 * runs it.
 *
 * Two ratchets hold the rest, each a resource file that may only shrink:
 * - `conformance/js-failing.txt` names the programs panorama does not answer yet. A listed program must still fail, and an
 *   unlisted one must pass: a regression cannot hide.
 * - `conformance/js-unexecuted.txt` names the functions of ktox_lib.js and ktox_sequence.js no program executes. Each is
 *   wrapped to record its calls; the list is checked when the whole corpus ran.
 */
@RunWith(Parameterized::class)
class JsConformanceTest(
    private val program: ConformanceProgram,
) {
    @Test
    fun `answers as the JVM answers`() {
        val expected = program.jvmAnswer
        val (answer, js) = run(program)
        ran.add(program.id)
        if (program.id in failing) {
            assertTrue(
                answer != expected,
                "${program.id} now answers as the JVM does: take it off conformance/js-failing.txt",
            )
            return
        }
        assertEquals(expected, answer, "${program.id} on V8:\n--- Kotlin:\n${program.text}\n--- js:\n$js")
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.programs.map { arrayOf<Any>(it) }

        private val failing: Set<String> by lazy { listed("/conformance/js-failing.txt") }

        private val ran: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val defined: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val executed: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val tempDir: File by lazy { Files.createTempDirectory("ktox-js-conformance").toFile().apply { deleteOnExit() } }

        private val sequenceLib: String by lazy {
            checkNotNull(JsConformanceTest::class.java.getResourceAsStream("/ktox_sequence.js")) { "ktox_sequence.js missing" }
                .bufferedReader()
                .readText()
        }

        private fun listed(name: String): Set<String> =
            (JsConformanceTest::class.java.getResource(name)?.readText() ?: "")
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .toSet()

        private const val STRICT = "\"use strict\";\n"

        /** The program's answer (or the error it died with) and the JS it ran. */
        private fun run(program: ConformanceProgram): Pair<String, String> {
            val js =
                try {
                    val file = File(tempDir, program.source.name).apply { writeText(program.text) }
                    val transpiler = KotlinToJsTranspiler(classpath = ConformanceCorpus.transpilerClasspath, useV8 = true)
                    try {
                        transpiler.transpile(file, allSourceFiles = listOf(file))
                    } finally {
                        transpiler.close()
                    }
                } catch (e: Exception) {
                    return "!! transpile: ${e.message?.lineSequence()?.firstOrNull()}" to ""
                }
            val dir = Files.createTempDirectory(tempDir.toPath(), "run").toFile()
            try {
                // Each part is a script of its own in one global scope, as a panorama page loads them: the names the
                // runtime adds are told apart from the page's, and only they are wrapped.
                val scripts =
                    listOf(
                        "var __ktox_before = new Set(Object.getOwnPropertyNames(globalThis));\nvar $ = { Msg: function () {} };",
                        STRICT + KtoxJsRuntime.lib,
                        STRICT + sequenceLib,
                        WRAP,
                        STRICT + KtoxJsRuntime.panorama,
                        STRICT + js + "\n" + ASK,
                    ).mapIndexed { i, text -> File(dir, "part$i.js").apply { writeText(text) }.absolutePath }
                val result = V8Engine.run(V8TestEngine.engineDir, scripts)
                val lines = result.output.lines()
                fun field(marker: String): String? = lines.firstOrNull { it.startsWith(marker) }?.removePrefix(marker)?.let { URLDecoder.decode(it, "UTF-8") }
                field("__ktox_defined:")?.let { d -> defined.addAll(d.split('\n').filter { it.isNotEmpty() }) }
                field("__ktox_executed:")?.let { e -> executed.addAll(e.split('\n').filter { it.isNotEmpty() }) }
                val answer = field("__ktox_answer:") ?: "!! ${result.output.take(2000)}"
                return answer to js
            } finally {
                dir.deleteRecursively()
            }
        }

        @JvmStatic
        @AfterClass
        fun `every runtime function is executed by a program, but those listed`() {
            if (ran.size < ConformanceCorpus.programs.size) return
            val unexecuted = defined - executed
            val listed = listed("/conformance/js-unexecuted.txt")
            val newlyUnexecuted = (unexecuted - listed).sorted()
            val nowExecuted = (listed - unexecuted).sorted()
            if (newlyUnexecuted.isNotEmpty() || nowExecuted.isNotEmpty()) {
                fail(
                    "the JS runtime functions no conformance program executes are not conformance/js-unexecuted.txt:\n" +
                        (if (newlyUnexecuted.isEmpty()) "" else "no program executes (add a program that does):\n" + newlyUnexecuted.joinToString("\n") { "  $it" } + "\n") +
                        (if (nowExecuted.isEmpty()) "" else "executed now (take them off the list):\n" + nowExecuted.joinToString("\n") { "  $it" }),
                )
            }
        }

        /** Wraps every function the runtime scripts added to the global object, recording its calls. */
        private val WRAP =
            """
            var __ktox_defined = [];
            var __ktox_executed = new Set();
            for (const k of Object.getOwnPropertyNames(globalThis)) {
              if (__ktox_before.has(k) || k.startsWith("__ktox")) continue;
              const f = globalThis[k];
              if (typeof f !== "function") continue;
              __ktox_defined.push(k);
              globalThis[k] = function (...args) {
                __ktox_executed.add(k);
                return new.target ? Reflect.construct(f, args, new.target) : f.apply(this, args);
              };
            }
            """.trimIndent()

        /** Asks `probe()`, and prints its answer and the runtime's record, each URI-encoded on its own line. */
        private val ASK =
            """
            var __ktox_answer;
            try {
              __ktox_answer = String(probe());
            } catch (e) {
              __ktox_answer = "!! " + (e && e.stack ? e.stack : String(e));
            }
            print("__ktox_answer:" + encodeURIComponent(__ktox_answer));
            print("__ktox_defined:" + encodeURIComponent(__ktox_defined.join("\n")));
            print("__ktox_executed:" + encodeURIComponent(Array.from(__ktox_executed).join("\n")));
            """.trimIndent()
    }
}
