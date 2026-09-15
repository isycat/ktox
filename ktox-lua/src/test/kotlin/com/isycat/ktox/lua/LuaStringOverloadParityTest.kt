package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * THE String/Char surface guarantee, keyed by OVERLOAD and joined to a Kotlin-parity runtime table:
 * every probe must either answer what the REAL Kotlin stdlib answered in this JVM, or be REJECTED at
 * transpile time with a message naming the member. The JS twin is `JsStringOverloadParityTest`.
 *
 * [LuaStringMemberSurfaceTest] is keyed by NAME, which is why forty WRONG ANSWERS passed it (pocket2
 * KTOX-ISSUES #235) — and worse, the emitter NEVER rejected: `isKtoxLibFunction` answered "is this
 * name registered in STRING_FUNCTIONS", so every name added to that registry bought an exemption from
 * the unlowered-member guard AND a route to a `ktox_<name>` helper ktox-lib.lua does not define.
 *
 * Each probe is transpiled and LOADED on its own, because five of them emitted lua that does not even
 * load (`return "abc":get(1)`) — a syntax error takes the whole chunk, so a batched harness would
 * report one failure for thirty working probes.
 */
class LuaStringOverloadParityTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File
    private lateinit var globals: Globals
    private lateinit var timeLimit: LuaTimeLimit

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-string-overload").toFile()
        globals = JsePlatform.standardGlobals()
        // Restarted for each probe, so a probe that loops forever fails on its own instead of hanging the suite.
        timeLimit = LuaTimeLimit().also { globals.load(it) }
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    /** How Kotlin's answer reads once lua has `tostring`ed it. */
    private fun expected(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double ->
                if (v == Math.floor(v) && !v.isInfinite()) v.toInt().toString() else v.toString()
            is Float -> expected(v.toDouble())
            else -> v.toString()
        }

    @Test
    fun `every String and Char overload is Kotlin-correct or rejected by name`() {
        val failures = mutableListOf<String>()
        for ((index, probe) in STRING_SURFACE_PROBES.withIndex()) {
            val (expr, want) = probe
            val lua =
                try {
                    transpile("fun probe$index() = $expr")
                } catch (e: KtoxUnsupportedException) {
                    // A rejection is a legitimate answer — the loud half of the contract — but it has
                    // to NAME the member, or an author cannot act on it.
                    val message = e.message.orEmpty()
                    if (membersOf(expr).none { it in message }) {
                        failures += "$expr  ->  rejected without naming a member: ${message.take(200)}"
                    }
                    continue
                }
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n")
            val actual =
                runCatching {
                    timeLimit.restart()
                    globals.load(chunk, "Test.lua").call()
                    globals.load("return tostring(probe$index())", "probe.lua").call().tojstring()
                }.getOrElse { "!! ${it.message?.lineSequence()?.first()}" }
            if (actual != expected(want)) {
                failures += "$expr  ->  $actual   want ${expected(want)}\n      emitted: ${emission(chunk)}"
            }
        }
        assertTrue(
            failures.isEmpty(),
            "${failures.size} of ${STRING_SURFACE_PROBES.size} String/Char overloads answer something " +
                "other than Kotlin's answer and are not rejected either:\n" +
                failures.joinToString("\n") { "  $it" },
        )
    }

    /** The `return` line of the emitted probe — what to read when a verdict is wrong. */
    private fun emission(chunk: String): String =
        chunk.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("return ") }?.take(160) ?: "?"

    private companion object {
        /** Every member the overload names — a rejection must cite at least one of them. */
        fun membersOf(expr: String): List<String> =
            Regex("""\.([A-Za-z][A-Za-z0-9]*)""").findAll(expr).map { it.groupValues[1] }.toList()
    }
}
