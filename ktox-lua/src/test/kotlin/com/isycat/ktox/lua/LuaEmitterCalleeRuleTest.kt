package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * THE RULE inside the lua EMITTER: a call the frontend bound to a program declaration keeps that
 * declaration's route through every language-specific rendering — a member named as a stdlib
 * lowering (`to`) is the member, an extension `operator fun invoke` through a local is the
 * extension's free face, an override of an interface's operator is an operator by its descriptor
 * whatever keyword the override repeats — and a declaration the target's grammar cannot spell is
 * refused at transpile time rather than shipped as a load-time syntax error.
 */
class LuaEmitterCalleeRuleTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-emitter-callee-rule").toFile()

    private fun transpile(
        source: String,
        fileName: String = "Test.kt",
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(
        chunks: List<String>,
        entry: String = "probe",
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        chunks.forEachIndexed { i, chunk -> globals.load(chunk, "@Chunk$i.lua").call() }
        return globals.get(entry).call().tojstring()
    }

    private fun runOrFail(
        lua: String,
        expected: String,
    ) {
        val got = runCatching { run(listOf(lua)) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$lua", it) }
        assertEquals(expected, got, lua)
    }

    /**
     * A dotted call to a program member named `to` is that member: the Pair lowering
     * (`{a, b}`) applies only to a call the frontend bound to `kotlin.to`. The plain-dot chain
     * keyed the lowering on the callee's NAME, so `e.to(3)` built a table where the infix
     * `e to 4` and the safe call `m?.to(8)` — both routed by the binding — called the member.
     */
    @Test
    fun `a dotted call to a program member named to is the member, never the Pair lowering`() {
        val lua =
            transpile(
                """
                class Ev(val n: Int) {
                    infix fun to(x: Int): String = "ev:" + n + ":" + x
                }

                fun probe(): String {
                    val e = Ev(1)
                    val m: Ev? = Ev(2)
                    val p = 3 to 4
                    val q = 5.to(6)
                    return e.to(3) + " " + (e to 4) + " " + (m?.to(8) ?: "-") + " " + p.first + "," + p.second + " " +
                        q.first + "," + q.second + " " + mapOf(1 to "a")[1]
                }
                """,
            )
        assertContains(lua, "e:to(3)", message = "the member is called as the member:\n$lua")
        assertFalse(lua.contains("ktox_pairOf(e, 3)"), "a program member named `to` never builds a Pair:\n$lua")
        assertContains(lua, "ktox_pairOf(5, 6)", message = "the stdlib's own `to` still builds the Pair:\n$lua")
        runOrFail(lua, "ev:1:3 ev:1:4 ev:2:8 3,4 5,6 a")
    }

    /**
     * An EXTENSION `operator fun invoke` called through a local is the extension's free face,
     * receiver first — `Voice2_invoke(v, 4)`, the name its declaration emitted under. The bare
     * call rendered `v:invoke(4)` beside `function Voice2_invoke(self, x)` — a nil method — where
     * core had already stamped the call [KtoxLoweringPass.LOCAL_INVOKE] for exactly this face.
     */
    @Test
    fun `an extension invoke through a local is the extension's free face`() {
        val lua =
            transpile(
                """
                class Voice2(val n: String)

                operator fun Voice2.invoke(x: Int): String = "voice:" + n + ":" + x

                class Member {
                    operator fun invoke(x: Int): String = "member:" + x
                }

                fun probe(): String {
                    val v = Voice2("a")
                    val m = Member()
                    val f: (Int) -> String = { "fn:" + it }
                    return v(4) + " " + m(5) + " " + f(6)
                }
                """,
            )
        assertContains(lua, "function Voice2_invoke(self, x)", message = "the declaration's free face:\n$lua")
        assertContains(lua, "Voice2_invoke(v, 4)", message = "the call through the local is that face:\n$lua")
        assertFalse(lua.contains("v:invoke(4)"), "never a method the receiver does not carry:\n$lua")
        runOrFail(lua, "voice:a:4 member:5 fn:6")
    }

    /**
     * An override of an interface's `operator fun invoke` written WITHOUT the keyword (legal
     * Kotlin: the modifier is inherited) is an operator by its descriptor, so the class emits
     * `__call` and `hl(3)` — the local's bare call, the interface-typed call — dispatches. The
     * class emitter keyed every operator metamethod on the PSI keyword, so the override got no
     * `__call` and the call was "attempt to call a table".
     */
    @Test
    fun `an override of an interface's operator invoke without the keyword rides __call`() {
        val lua =
            transpile(
                """
                interface Handler {
                    operator fun invoke(x: Int): String
                }

                interface Adder {
                    operator fun plus(other: Int): Int
                }

                class Hl : Handler {
                    override fun invoke(x: Int): String = "hl:" + x
                }

                class Num(val n: Int) : Adder {
                    override fun plus(other: Int): Int = n + other
                }

                fun call(h: Handler): String = h(7)

                fun probe(): String {
                    val hl = Hl()
                    val h: Handler = Hl()
                    return hl(3) + " " + h(4) + " " + call(Hl()) + " " + (Num(1) + 2)
                }
                """,
            )
        assertContains(lua, "Hl.__call", message = "the override is an operator by its descriptor:\n$lua")
        assertContains(lua, "Num.__add", message = "every operator metamethod reads the descriptor:\n$lua")
        runOrFail(lua, "hl:3 hl:4 hl:7 3")
    }

    /**
     * A TOP-LEVEL function named with a lua reserved word (`fun repeat(x: Int)`) has no spelling
     * a `function repeat(x)` statement can carry, so it is refused with its name — the local
     * function's rule — rather than emitted as the load-time syntax error the whole file dies of.
     */
    @Test
    fun `a top-level function named with a lua reserved word is renamed, declaration and call alike`() {
        // Refused loudly once; core renames a reserved-word top-level declaration now, as it renames a local, and
        // every reference follows (LuaReservedDeclarationNamesTest executes the cross-file case).
        val lua =
            transpile(
                """
                fun repeat(x: Int): Int = x * 2

                fun probe(): Int = repeat(3)
                """,
            )
        assertContains(lua, "function repeat_(", message = "the declaration is respelled:\n$lua")
        assertContains(lua, "repeat_(3)", message = "the call follows:\n$lua")
    }
}
