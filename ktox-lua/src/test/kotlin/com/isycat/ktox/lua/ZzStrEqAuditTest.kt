package com.isycat.ktox.lua

import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY probe — deleted before the audit finishes. */
class ZzStrEqAuditTest {
    private val tempDir: File = Files.createTempDirectory("ktox-audit-lua").toFile()
    private val out = StringBuilder()

    private data class Case(val expr: String, val expected: Any?)

    private fun c(
        expr: String,
        expected: Any?,
    ) = Case(expr, expected)

    private fun transpile(source: String): String {
        val t = KotlinToLuaTranspiler()
        try {
            val f = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return t.transpile(f, allSourceFiles = listOf(f))
        } finally {
            t.close()
        }
    }

    private fun norm(v: Any?): String =
        when (v) {
            null -> "nil"
            is Double ->
                when {
                    v.isNaN() -> "NaN"
                    v == Math.floor(v) && !v.isInfinite() -> v.toInt().toString()
                    else -> v.toString()
                }
            else -> v.toString()
        }

    private fun luaGlobals(lua: String): Globals {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString("\n"), "Test.lua").call()
        return globals
    }

    private fun evalCase(
        globals: Globals,
        fn: String,
    ): String =
        runCatching {
            globals.load("return tostring($fn())", "case.lua").call().tojstring()
        }.getOrElse { "!!RUNTIME ${it.message?.take(200)}" }

    private fun body(
        lua: String,
        fn: String,
    ): String {
        val lines = lua.lines()
        val start = lines.indexOfFirst { it.trimStart().startsWith("function $fn(") }
        if (start < 0) return "(not found)"
        val end = lines.drop(start).indexOfFirst { it == "end" }
        return lines.subList(start, if (end < 0) lines.size else start + end + 1).joinToString("\n")
    }

    private fun probe(
        group: String,
        prelude: String,
        cases: List<Case>,
    ) {
        val src =
            prelude + "\n" +
                cases.mapIndexed { i, k -> "fun case$i() = ${k.expr}" }.joinToString("\n")
        val lua = runCatching { transpile(src) }.getOrNull()
        lua?.let { scratch("audit-lua-$group-full.lua").writeText(it) }
        val globals = lua?.let { runCatching { luaGlobals(it) }.getOrNull() }
        if (globals != null) {
            cases.forEachIndexed { i, k -> record(group, k, evalCase(globals, "case$i"), body(lua, "case$i")) }
            return
        }
        val loadError =
            runCatching { luaGlobals(lua ?: "") }.exceptionOrNull()?.message?.take(200) ?: "transpile failed"
        cases.forEach { record(group, it, "!!WHOLE-FILE $loadError", "") }
    }

    private fun record(
        group: String,
        k: Case,
        actualRaw: String,
        emitted: String,
    ) {
        val expected = norm(k.expected)
        val actual = if (actualRaw.lowercase().removePrefix("-") == "nan") "NaN" else actualRaw
        if (actual == expected) return
        out.append("[$group] ${k.expr}\n")
        out.append("  kotlin: $expected\n  lua   : $actual\n")
        if (emitted.isNotBlank()) out.append("  emit  : ${emitted.replace("\n", "\n          ")}\n")
        out.append("\n")
    }

    private val d = '$'

    /** Declarations with NO `===` in them — that operator poisons the whole emitted chunk. */
    private val prelude =
        """
        data class P(val x: Int, val y: String)
        enum class E { A, B }
        class Eqq(val x: Int) {
            override fun equals(other: Any?): Boolean = other is Eqq && other.x == x
            override fun hashCode(): Int = x
        }
        class Holder(val xs: List<Int>)
        fun mkA(): List<Int> = listOf(1, 2)
        fun mkB(): List<Int> = listOf(1, 2)
        fun eqParams(a: List<Int>, b: List<Int>): Boolean = a == b
        fun eqLocals(): Boolean { val a: List<Int> = listOf(1, 2); val b: List<Int> = listOf(1, 2); return a == b }
        fun eqAny(): Boolean { val a: Any = listOf(1, 2); val b: Any = listOf(1, 2); return a == b }
        fun eqNullable(): Boolean { val a: List<Int>? = listOf(1, 2); val b: List<Int>? = listOf(1, 2); return a == b }
        fun eqMutable(): Boolean { val a: MutableList<Int> = mutableListOf(1, 2); return a == listOf(1, 2) }
        fun eqProp(): Boolean = Holder(listOf(1, 2)).xs == listOf(1, 2)
        fun whenList(): String = when (listOf(1, 2)) { listOf(1, 2) -> "hit"; else -> "miss" }
        fun whenData(v: P): String = when (v) { P(1, "x") -> "hit"; else -> "miss" }
        fun whenEqq(v: Eqq): String = when (v) { Eqq(1) -> "hit"; else -> "miss" }
        fun whenStr(v: String): String = when (v) { "a", "b" -> "AB"; else -> "?" }
        fun whenEnum(v: E): String = when (v) { E.A -> "A"; E.B -> "B" }
        fun boxedEq(): Boolean { val a: Int? = 1000; val b: Int? = 1000; return a == b }
        fun tmplBool(): String { val b = true; return "v=${d}b" }
        fun tmplNull(): String { val s: String? = null; return "v=${d}s" }
        fun tmplPct(): String { val n = 5; return "100% of ${d}n" }
        fun tmplList(): String = "v=${d}{listOf(1, 2)}"
        fun tmplEnum(): String = "v=${d}{E.A}"
        fun tmplLambda(): String = "v=${d}{listOf(1, 2).map { it * 2 }}"
        fun tmplBrace(): String = "v=${d}{"}"}"
        fun tmplPossessive(): String { val name = "axe"; return "${d}name's" }
        fun tmplAdjacent(): String { val name = "axe"; return "${d}{name}s" }
        fun tmplChar(): String = "v=${d}{'x'}"
        fun tmplDouble(): String = "v=${d}{1.0}"
        fun tmplIntDiv(): String = "v=${d}{5 / 2}"
        fun tmplNested(): String = "a ${d}{"b${d}{"c"}d"} e"
        fun forChars(): Int { var n = 0; for (ch in "abc") n += ch.code; return n }
        fun plusAssign(): String { var s = ""; for (i in 1..3) s += i; return s }
        fun charArr(): String = String(charArrayOf('a', 'b'))
        """.trimIndent()

    private val identPrelude =
        """
        data class P(val x: Int, val y: String)
        enum class E { A, B }
        fun strIdent(p: String): Boolean { val a = "ab"; return a === (p + "b") }
        fun strIdentNe(p: String): Boolean { val a = "ab"; return a !== (p + "b") }
        fun dataIdent(): Boolean { val a = P(1, "x"); val b = P(1, "x"); return a === b }
        fun enumIdent(): Boolean = E.A === E.A
        """.trimIndent()

    /** The same declarations, evaluated by the REAL Kotlin compiler in this JVM. */
    private fun jvmStrIdent(p: String): Boolean {
        val a = "ab"
        @Suppress("ReplaceCallWithBinaryOperator")
        return a === (p + "b")
    }

    @Test
    fun referentialIdentity() {
        probe(
            "ident",
            identPrelude,
            listOf(
                c("""strIdent("a")""", jvmStrIdent("a")),
                c("""strIdentNe("a")""", !jvmStrIdent("a")),
                c("""dataIdent()""", false),
                c("""enumIdent()""", true),
            ),
        )
        dump("audit-lua-ident")
    }

    @Test
    fun literalIndexing() {
        probe(
            "lit",
            """
            data class P(val x: Int, val y: String)
            enum class E { A, B }
            """.trimIndent(),
            listOf(
                c("""mapOf(E.A to 5)[E.A]""", 5),
                c("""listOf("a", "b")[1]""", "b"),
            ),
        )
        dump("audit-lua-lit")
    }

    @Test
    fun equalityBeyondBinary() {
        probe(
            "eq2",
            prelude,
            listOf(
                c("""eqLocals()""", true),
                c("""eqParams(listOf(1, 2), listOf(1, 2))""", true),
                c("""mkA() == mkB()""", true),
                c("""eqAny()""", true),
                c("""eqNullable()""", true),
                c("""eqMutable()""", true),
                c("""eqProp()""", true),
                c("""listOf(1, 2) != listOf(1, 3)""", true),
                c("""setOf(1, 2) == setOf(2, 1)""", true),
                c("""mapOf("a" to 1, "b" to 2) == mapOf("b" to 2, "a" to 1)""", true),
                // equality reached INDIRECTLY, through a member that has to use it
                c("""listOf(P(1, "a")).contains(P(1, "a"))""", true),
                c("""listOf(P(1, "a")).indexOf(P(1, "a"))""", 0),
                c("""listOf(listOf(1)).contains(listOf(1))""", true),
                c("""listOf(1, 2) in listOf(listOf(1, 2))""", true),
                c("""listOf(P(1, "a"), P(1, "a")).distinct().size""", 1),
                c("""listOf(P(1, "a"), P(1, "a")).toSet().size""", 1),
                c("""setOf(P(1, "a"), P(1, "a")).size""", 1),
                c("""listOf(P(1, "a"), P(1, "a")).groupBy { it }.size""", 1),
                c("""listOf(P(1, "a"), P(2, "b")).minus(P(1, "a")).size""", 1),
                c("""(listOf(P(1, "a")) + listOf(P(1, "a"))).distinct().size""", 1),
                c("""listOf(1, 2).union(listOf(2, 3)).size""", 3),
                c("""listOf(1, 2).intersect(listOf(2, 3)).size""", 1),
                c("""mapOf(P(1, "a") to 5).containsKey(P(1, "a"))""", true),
                c("""mapOf(E.A to 5).getValue(E.A)""", 5),
                c("""listOf(Eqq(1)).contains(Eqq(1))""", true),
                c("""Eqq(1) == Eqq(1)""", true),
                c("""Eqq(1) != Eqq(2)""", true),
                c("""whenList()""", "hit"),
                c("""whenData(P(1, "x"))""", "hit"),
                c("""whenEqq(Eqq(1))""", "hit"),
                c("""whenStr("b")""", "AB"),
                c("""whenEnum(E.B)""", "B"),
                c("""boxedEq()""", true),
                c("""listOf(Double.NaN).contains(Double.NaN)""", true),
                c("""'a'.toString() == "a"""", true),
                c("""listOf("a", "b").containsAll(listOf("b", "a"))""", true),
                c("""listOf(1, 2).toString() == "[1, 2]"""", true),
            ),
        )
        dump("audit-lua-eq")
    }

    @Test
    fun stringsBeyond() {
        probe(
            "str2",
            prelude,
            listOf(
                c("""tmplBool()""", "v=true"),
                c("""tmplNull()""", "v=null"),
                c("""tmplPct()""", "100% of 5"),
                c("""tmplList()""", "v=[1, 2]"),
                c("""tmplEnum()""", "v=A"),
                c("""tmplLambda()""", "v=[2, 4]"),
                c("""tmplBrace()""", "v=}"),
                c("""tmplPossessive()""", "axe's"),
                c("""tmplAdjacent()""", "axes"),
                c("""tmplChar()""", "v=x"),
                c("""tmplDouble()""", "v=1.0"),
                c("""tmplIntDiv()""", "v=2"),
                c("""tmplNested()""", "a bcd e"),
                c(""""".split(",").size""", "".split(",").size),
                c(""""".split(",")[0].isEmpty()""", true),
                c(""""a b  c".split(" ").size""", "a b  c".split(" ").size),
                c(""""a,b".split(",").joinToString("|")""", "a,b".split(",").joinToString("|")),
                c(""""abc".split("").joinToString("|")""", "abc".split("").joinToString("|")),
                c(""""hello".removePrefix("he")""", "hello".removePrefix("he")),
                c(""""hello".removeSuffix("lo")""", "hello".removeSuffix("lo")),
                c(""""(x)".removeSurrounding("(", ")")""", "(x)".removeSurrounding("(", ")")),
                c(""""abcdef".replaceRange(1, 3, "X")""", "abcdef".replaceRange(1, 3, "X")),
                c(""""a%b".replace("b", "%c")""", "a%b".replace("b", "%c")),
                c(""""a.b".replace(".", "%.")""", "a.b".replace(".", "%.")),
                c(""""axb".replace("x", "\\")""", "axb".replace("x", "\\")),
                c(""""a-b".replaceFirst("-", "+")""", "a-b".replaceFirst("-", "+")),
                c(""""aXbXc".replaceFirst("X", "_")""", "aXbXc".replaceFirst("X", "_")),
                c(""""abc".contains("B", ignoreCase = true)""", "abc".contains("B", ignoreCase = true)),
                c(""""a" in "abc"""", "a" in "abc"),
                c(""""a.b.c".substringAfterLast(".")""", "a.b.c".substringAfterLast(".")),
                c(""""12a".toIntOrNull()""", "12a".toIntOrNull()),
                c(""""12".toIntOrNull()""", "12".toIntOrNull()),
                c(""""1.5".toDouble()""", "1.5".toDouble()),
                c(""""abc".compareTo("ABC", ignoreCase = true)""", "abc".compareTo("ABC", ignoreCase = true)),
                c(""""a".repeat(0)""", "a".repeat(0)),
                c(""""abc".dropLast(1)""", "abc".dropLast(1)),
                c(""""abc".toList().size""", "abc".toList().size),
                c(""""abc".fold("") { a, ch -> a + ch }""", "abc".fold("") { a, ch -> a + ch }),
                c(
                    """"abc".mapIndexed { i, ch -> "${d}i${d}ch" }.joinToString("")""",
                    "abc".mapIndexed { i, ch -> "$i$ch" }.joinToString(""),
                ),
                c(""""cba".toCharArray().sorted().joinToString("")""", "cba".toCharArray().sorted().joinToString("")),
                c(""""abc".indices.last""", "abc".indices.last),
                c("""forChars()""", 'a'.code + 'b'.code + 'c'.code),
                c("""plusAssign()""", "123"),
                c("""charArr()""", "ab"),
                c("""'a'.isLetter()""", 'a'.isLetter()),
                c("""' '.isWhitespace()""", ' '.isWhitespace()),
                c("""'A'.isUpperCase()""", 'A'.isUpperCase()),
                c("""'A'.lowercaseChar().toString()""", 'A'.lowercaseChar().toString()),
                c("""97.toChar().toString()""", 97.toChar().toString()),
                c("""('a' in 'a'..'z')""", ('a' in 'a'..'z')),
                c("""('a' in 'b'..'z')""", ('a' in 'b'..'z')),
                c("""'a'.compareTo('b')""", 'a'.compareTo('b')),
                c(""""ab".toCharArray().joinToString("")""", "ab".toCharArray().joinToString("")),
                c(""""abc".isNotBlank()""", "abc".isNotBlank()),
                c("""" ".isBlank()""", " ".isBlank()),
                c("""(null as String?).orEmpty()""", (null as String?).orEmpty()),
                c("""(null as String?).isNullOrEmpty()""", (null as String?).isNullOrEmpty()),
                c(""""a\rb".length""", "a\rb".length),
                c(""""abc".windowed(2).joinToString("|")""", "abc".windowed(2).joinToString("|")),
                c(""""abc".zipWithNext().size""", "abc".zipWithNext().size),
            ),
        )
        dump("audit-lua-str")
    }

    private fun scratch(name: String): File {
        val dir =
            File(
                "C:\\Users\\ellac\\AppData\\Local\\Temp\\claude\\D--w-pocket2\\" +
                    "55fc3814-e9d2-4813-98d3-08e6180a9f0d\\scratchpad",
            )
        dir.mkdirs()
        return File(dir, name)
    }

    private fun dump(name: String) {
        scratch("$name.txt").writeText(if (out.isEmpty()) "(no divergences)\n" else out.toString())
        out.clear()
    }
}
