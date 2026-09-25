package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Int arithmetic WRAPS at 32 bits, EXECUTED under LuaJ.
 *
 * Kotlin's Int is 32 bits: `Int.MAX_VALUE + 1` is -2147483648 and `100000 * 100000` is 1410065408. A lua number is a
 * double, which holds the un-wrapped result exactly, so both answered a plausible number Kotlin never produces -
 * silently, and in ordinary code. A product is the hard case: `Int.MAX_VALUE * Int.MAX_VALUE` is past 2^53, so a
 * double has already rounded it and wrapping afterwards wraps the wrong number; it is multiplied in halves instead.
 * Js/CppIntWrapTest run the same shapes.
 *
 * Every expected value is what the same Kotlin answers in this JVM.
 */
class LuaIntWrapTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-int-wrap").toFile()

    private fun probe(body: String): String =
        probeFile("fun probe(): String {" + System.lineSeparator() + body.trimIndent() + System.lineSeparator() + "}")

    private fun probeFile(
        source: String,
        runtime: String = "",
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        if (runtime.isNotBlank()) globals.load(runtime.trimIndent(), "engine.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message}" }
    }

    @Test
    fun `a sum and a difference wrap at the edges`() {
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        assertEquals(
            "${max + 1}|${min - 1}|${max + max}|${min + min}|${2 + 3}|${7 - 10}",
            probe(
                """
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                return "${'$'}{max + 1}|${'$'}{min - 1}|${'$'}{max + max}|${'$'}{min + min}|${'$'}{2 + 3}|${'$'}{7 - 10}"
                """,
            ),
        )
    }

    @Test
    fun `a product wraps, including one a double has already rounded`() {
        val a = 100000
        val max = Int.MAX_VALUE
        val min = Int.MIN_VALUE
        assertEquals(
            "${a * a}|${max * max}|${min * -1}|${-a * a}|${46341 * 46341}|${6 * 7}|${max * 2}",
            probe(
                """
                val a = 100000
                val max = Int.MAX_VALUE
                val min = Int.MIN_VALUE
                return "${'$'}{a * a}|${'$'}{max * max}|${'$'}{min * -1}|${'$'}{-a * a}|${'$'}{46341 * 46341}|" +
                    "${'$'}{6 * 7}|${'$'}{max * 2}"
                """,
            ),
        )
    }

    @Test
    fun `the one division and the one negation that wrap`() {
        val min = Int.MIN_VALUE
        val minus = -1
        assertEquals(
            "${min / minus}|${-min}|${7 / 2}|${-7 / 2}",
            probe(
                """
                val min = Int.MIN_VALUE
                val minus = -1
                return "${'$'}{min / minus}|${'$'}{-min}|${'$'}{7 / 2}|${'$'}{-7 / 2}"
                """,
            ),
        )
    }

    @Test
    fun `a compound assignment and a step wrap what they store`() {
        var x = Int.MAX_VALUE
        x += 1
        var y = Int.MIN_VALUE
        y -= 1
        var p = 100000
        p *= 100000
        var q = Int.MIN_VALUE
        q /= -1
        var i = Int.MAX_VALUE
        i++
        var j = Int.MIN_VALUE
        j--
        var k = Int.MAX_VALUE
        ++k
        assertEquals(
            "$x|$y|$p|$q|$i|$j|$k",
            probe(
                """
                var x = Int.MAX_VALUE
                x += 1
                var y = Int.MIN_VALUE
                y -= 1
                var p = 100000
                p *= 100000
                var q = Int.MIN_VALUE
                q /= -1
                var i = Int.MAX_VALUE
                i++
                var j = Int.MIN_VALUE
                j--
                var k = Int.MAX_VALUE
                ++k
                return "${'$'}x|${'$'}y|${'$'}p|${'$'}q|${'$'}i|${'$'}j|${'$'}k"
                """,
            ),
        )
    }

    @Test
    fun `a property and an array slot wrap through their compound assignment`() {
        class Counter(var n: Int)
        val c = Counter(Int.MAX_VALUE)
        c.n += 1
        val slots = intArrayOf(Int.MAX_VALUE, 3)
        slots[0] += 2
        slots[1] *= 1000000000
        assertEquals(
            "${c.n}|${slots[0]}|${slots[1]}",
            probeFile(
                """
                class Counter(var n: Int)

                fun probe(): String {
                    val c = Counter(Int.MAX_VALUE)
                    c.n += 1
                    val slots = intArrayOf(Int.MAX_VALUE, 3)
                    slots[0] += 2
                    slots[1] *= 1000000000
                    return "${'$'}{c.n}|${'$'}{slots[0]}|${'$'}{slots[1]}"
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `a Long is left alone and a Double is a Double`() {
        val big = 3000000000L
        val d = 2147483647.0
        assertEquals(
            "${big + 1L}|${d + 1.0}|${2147483647 + 0.5}",
            probe(
                """
                val big = 3000000000L
                val d = 2147483647.0
                return "${'$'}{big + 1L}|${'$'}{d + 1.0}|${'$'}{2147483647 + 0.5}"
                """,
            ),
        )
    }

    @Test
    fun `a wrapped sum inside a comparison and a step used as a value keep their meaning`() {
        val x = 5
        val y = 3
        var c = Int.MAX_VALUE
        val old = c++
        var d = Int.MAX_VALUE
        val new = ++d
        assertEquals(
            "${x + 1 > y}|${x - 9 > y}|${if (x + y > 7) "big" else "small"}|$old|$c|$new|$d",
            probe(
                """
                val x = 5
                val y = 3
                var c = Int.MAX_VALUE
                val old = c++
                var d = Int.MAX_VALUE
                val new = ++d
                return "${'$'}{x + 1 > y}|${'$'}{x - 9 > y}|${'$'}{if (x + y > 7) "big" else "small"}|${'$'}old|${'$'}c|${'$'}new|${'$'}d"
                """,
            ),
        )
    }

    @Test
    fun `a step used as a value stands wherever a value does`() {
        var c = Int.MAX_VALUE
        val old = c++
        var d = Int.MAX_VALUE
        val new = ++d
        var i = 0
        val xs = intArrayOf(10, 20, 30)
        val at = xs[i++]
        val s = "S" + i++
        val picked = listOf(1, 2, 3).map { i++ }
        listOf(1, 2).forEach { i++ }
        val branch = if (i > 0) i++ else -1
        val chosen = when (i) { 8 -> i++ else -> -1 }
        run { i++ }
        val t = Tally(Int.MAX_VALUE)
        val bumped = t.bump()
        val returned = t.back()
        var f = 16777216f
        val fo = f++
        var g = 16777216f
        val gn = ++g
        var l = 9007199254740000L
        val lo = l++
        var e = Int.MIN_VALUE
        val eo = e--
        assertEquals(
            "$old|$c|$new|$d|$at|$s|$picked|$branch|$chosen|$i|$bumped|${t.n}|$returned|$fo|$f|$gn|$g|$lo|$l|$eo|$e",
            probeFile(
                """
                class Tally(var n: Int) {
                    fun bump(): Int = n++

                    fun back(): Int {
                        return n--
                    }
                }

                fun probe(): String {
                    var c = Int.MAX_VALUE
                    val old = c++
                    var d = Int.MAX_VALUE
                    val new = ++d
                    var i = 0
                    val xs = intArrayOf(10, 20, 30)
                    val at = xs[i++]
                    val s = "S" + i++
                    val picked = listOf(1, 2, 3).map { i++ }
                    listOf(1, 2).forEach { i++ }
                    val branch = if (i > 0) i++ else -1
                    val chosen =
                        when (i) {
                            8 -> i++
                            else -> -1
                        }
                    run { i++ }
                    val t = Tally(Int.MAX_VALUE)
                    val bumped = t.bump()
                    val returned = t.back()
                    var f = 16777216f
                    val fo = f++
                    var g = 16777216f
                    val gn = ++g
                    var l = 9007199254740000L
                    val lo = l++
                    var e = Int.MIN_VALUE
                    val eo = e--
                    return "${'$'}old|${'$'}c|${'$'}new|${'$'}d|${'$'}at|${'$'}s|${'$'}picked|${'$'}branch|${'$'}chosen|${'$'}i|${'$'}bumped|${'$'}{t.n}|${'$'}returned|${'$'}fo|${'$'}f|${'$'}gn|${'$'}g|${'$'}lo|${'$'}l|${'$'}eo|${'$'}e"
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `a property with accessors wraps and rounds through its compound assignment and step`() {
        val h = makeHolder()
        h.hp = Int.MAX_VALUE
        h.hp += 1
        val afterPlus = h.hp
        h.hp = Int.MAX_VALUE
        h.hp++
        val afterStep = h.hp
        h.hp = Int.MAX_VALUE
        val old = h.hp++
        val new = ++h.hp
        h.hp = 100000
        h.hp *= 100000
        val product = h.hp
        val w = Wrap(makeHolder())
        w.h.hp = Int.MAX_VALUE
        val chained = w.h.hp++
        val chainedNow = w.h.hp
        h.speed = 0.1f
        h.speed += 0.2f
        val sum = h.speed
        h.speed = 16777216f
        h.speed++
        val stepped = h.speed
        assertEquals(
            "$afterPlus|$afterStep|$old|$new|$product|$chained|$chainedNow|$sum|$stepped",
            probeFile(
                """
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.externalSource

                @NativeName("Holder")
                interface Holder {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int

                    @get:NativeName("GetSpeed")
                    @set:NativeName("SetSpeed")
                    var speed: Float
                }

                @NativeName("makeHolder")
                fun makeHolder(): Holder = externalSource()

                class Wrap(val h: Holder)

                fun probe(): String {
                    val h = makeHolder()
                    h.hp = Int.MAX_VALUE
                    h.hp += 1
                    val afterPlus = h.hp
                    h.hp = Int.MAX_VALUE
                    h.hp++
                    val afterStep = h.hp
                    h.hp = Int.MAX_VALUE
                    val old = h.hp++
                    val new = ++h.hp
                    h.hp = 100000
                    h.hp *= 100000
                    val product = h.hp
                    val w = Wrap(makeHolder())
                    w.h.hp = Int.MAX_VALUE
                    val chained = w.h.hp++
                    val chainedNow = w.h.hp
                    h.speed = 0.1f
                    h.speed += 0.2f
                    val sum = h.speed
                    h.speed = 16777216f
                    h.speed++
                    val stepped = h.speed
                    return "${'$'}afterPlus|${'$'}afterStep|${'$'}old|${'$'}new|${'$'}product|${'$'}chained|${'$'}chainedNow|${'$'}sum|${'$'}stepped"
                }
                """.trimIndent(),
                runtime = engine,
            ),
        )
    }

    private class Tally(var n: Int) {
        fun bump(): Int = n++

        fun back(): Int {
            return n--
        }
    }

    private class Holder {
        var hp: Int = 0
        var speed: Float = 0f
    }

    private fun makeHolder(): Holder = Holder()

    private class Wrap(val h: Holder)

    /** What the engine provides: a handle whose accessors are its own methods. */
    private val engine =
        """
        function makeHolder()
            return setmetatable({ hp = 0, speed = 0 }, { __index = {
                GetHp = function(self) return self.hp end,
                SetHp = function(self, v) self.hp = v end,
                GetSpeed = function(self) return self.speed end,
                SetSpeed = function(self, v) self.speed = v end,
            } })
        end
        """
}
