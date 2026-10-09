package com.isycat.ktox.js

import com.isycat.ktox.conformance.ConformanceCorpus
import com.isycat.ktox.conformance.ConformanceLedger
import com.isycat.ktox.conformance.ConformanceProgram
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

/**
 * Every program of the conformance corpus (ktox-conformance), transpiled for panorama and run on the V8 the build supplies
 * (the version Valve's Panorama runs) after the runtime a panorama page loads, answers what the same Kotlin answers on the
 * JVM. No expected value is written by hand: the corpus module compiles each program, and [ConformanceProgram.jvmAnswer]
 * runs it.
 *
 * Two ratchets hold the rest, each a resource file that may only shrink:
 * - `conformance/js-failing.txt` names the programs panorama does not answer yet. A listed program must still fail, and an
 *   unlisted one must pass: a regression cannot hide.
 * - `conformance/js-unexecuted.txt` names the functions of ktox_lib.js and the runtime library no program executes. Each is
 *   wrapped to record its calls; the build's checkConformanceLedger holds the list to what every shard's JVM
 *   recorded, once the whole corpus ran.
 */
abstract class JsConformanceTest(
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
        private val failing: Set<String> by lazy { listed("/conformance/js-failing.txt") }

        private val ran: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val defined: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val executed: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private val tempDir: File by lazy { Files.createTempDirectory("ktox-js-conformance").toFile().apply { deleteOnExit() } }

        private fun listed(name: String): Set<String> =
            (JsConformanceTest::class.java.getResource(name)?.readText() ?: "")
                .lineSequence()
                .map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() }
                .toSet()

        private const val STRICT = "\"use strict\";\n"

        /** The transpiler of the shard this JVM runs ([ConformanceCorpus.writeShard]), and that shard's files. */
        private var shard: Pair<KotlinToJsTranspiler, Map<String, File>>? = null

        /** [program] transpiled by its shard's transpiler, every file of the shard parsed into it before the first. */
        @Synchronized
        private fun transpile(program: ConformanceProgram): String {
            val current = shard?.takeIf { program.id in it.second } ?: run {
                // A shard's own: a session built over another shard's lowered trees is not one the frontend can redo.
                shard?.first?.close()
                val files = ConformanceCorpus.writeShard(ConformanceCorpus.shardOf(program), 1, File(tempDir, "shard"))
                val transpiler = KotlinToJsTranspiler(classpath = ConformanceCorpus.transpilerClasspath, useV8 = true)
                for (file in files.values) transpiler.parseFile(file)
                (transpiler to files).also { shard = it }
            }
            val file = current.second.getValue(program.id)
            return current.first.transpile(file, allSourceFiles = listOf(file))
        }

        /** The program's answer (or the error it died with) and the JS it ran. */
        private fun run(program: ConformanceProgram): Pair<String, String> {
            val js =
                try {
                    transpile(program)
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
                        wrap,
                        STRICT + KtoxJsRuntime.panorama,
                        STRICT + js + "\n" + ASK,
                    ).mapIndexed { i, text -> File(dir, "part$i.js").apply { writeText(text) } }
                // The JVM's one runner, each program in a global scope of its own ([V8Session]).
                val result = V8Session.run(scripts)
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

        /**
         * What this JVM ran, and the runtime functions defined and executed, for the build's checkConformanceLedger: a
         * shard holds a part of the corpus, and only the union of every shard answers for the runtime.
         */
        @JvmStatic
        @AfterClass
        fun `record what this JVM ran for the unexecuted ledger`() {
            ConformanceLedger.record("js", ran, defined, executed)
        }

        /**
         * Wraps every function the runtime script added to the global object, recording its calls, and every `class` it
         * declared: a class is a lexical binding no property of the global object names, so its methods went uncounted and
         * the class stood on the ledger by name alone, executed or not. Each of its prototype methods and accessors is
         * recorded as `ktox_X.m`, a static as `ktox_X.static.m` (lua's ledger names a table's members `t.f` alike), and the
         * binding is rebound to a constructor that records `ktox_X.new` and builds through the class with the caller's
         * `new.target`, so a program's subclass and `instanceof` see the class's own prototype.
         */
        private val wrap: String by lazy {
            val classes = Regex("""^class (ktox_\w+)""", RegexOption.MULTILINE).findAll(KtoxJsRuntime.lib).map { it.groupValues[1] }.toList()
            """
            var __ktox_defined = [];
            var __ktox_executed = new Set();
            const __ktox_classes = new Set(${classes.joinToString(",", "[", "]") { "\"$it\"" }});
            for (const k of Object.getOwnPropertyNames(globalThis)) {
              if (__ktox_before.has(k) || k.startsWith("__ktox") || __ktox_classes.has(k)) continue;
              const f = globalThis[k];
              if (typeof f !== "function") continue;
              __ktox_defined.push(k);
              globalThis[k] = function (...args) {
                __ktox_executed.add(k);
                return new.target ? Reflect.construct(f, args, new.target) : f.apply(this, args);
              };
            }
            function __ktox_wrapMembers(owner, prefix) {
              for (const m of Object.getOwnPropertyNames(owner)) {
                if (m === "constructor" || m === "length" || m === "name" || m === "prototype") continue;
                const d = Object.getOwnPropertyDescriptor(owner, m);
                if (!d.configurable) continue;
                const label = prefix + m;
                if (typeof d.value === "function") {
                  const f = d.value;
                  __ktox_defined.push(label);
                  d.value = function (...args) { __ktox_executed.add(label); return f.apply(this, args); };
                } else if (typeof d.get === "function" || typeof d.set === "function") {
                  __ktox_defined.push(label);
                  const g = d.get, s = d.set;
                  if (g) d.get = function () { __ktox_executed.add(label); return g.call(this); };
                  if (s) d.set = function (v) { __ktox_executed.add(label); return s.call(this, v); };
                } else {
                  continue;
                }
                Object.defineProperty(owner, m, d);
              }
            }
            function __ktox_wrapClass(name, C) {
              __ktox_wrapMembers(C.prototype, name + ".");
              __ktox_wrapMembers(C, name + ".static.");
              const label = name + ".new";
              __ktox_defined.push(label);
              const W = function (...args) { __ktox_executed.add(label); return Reflect.construct(C, args, new.target || W); };
              W.prototype = C.prototype;
              Object.setPrototypeOf(W, C);
              Object.defineProperty(W, "name", { value: name, configurable: true });
              // The runtime also publishes the class on the global object (a page's scripts read it there); one wrapper.
              if (Object.getOwnPropertyDescriptor(globalThis, name)) globalThis[name] = W;
              return W;
            }
            """.trimIndent() + "\n" + classes.joinToString("\n") { "$it = __ktox_wrapClass(\"$it\", $it);" }
        }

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

/** Shard 0 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class JsConformanceTest0(
    program: ConformanceProgram,
) : JsConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(0).map { arrayOf<Any>(it) }
    }
}

/** Shard 1 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class JsConformanceTest1(
    program: ConformanceProgram,
) : JsConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(1).map { arrayOf<Any>(it) }
    }
}

/** Shard 2 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class JsConformanceTest2(
    program: ConformanceProgram,
) : JsConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(2).map { arrayOf<Any>(it) }
    }
}

/** Shard 3 of the corpus ([ConformanceCorpus.SHARDS]): Gradle hands each shard class a test JVM. */
@RunWith(Parameterized::class)
class JsConformanceTest3(
    program: ConformanceProgram,
) : JsConformanceTest(program) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun programs(): List<Array<Any>> = ConformanceCorpus.shard(3).map { arrayOf<Any>(it) }
    }
}
