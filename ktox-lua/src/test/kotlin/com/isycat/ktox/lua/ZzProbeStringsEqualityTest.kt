package com.isycat.ktox.lua

import org.luaj.vm2.Globals
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** TEMPORARY probe — deleted before the audit finishes. */
class ZzProbeStringsEqualityTest {
    private val tempDir: File = Files.createTempDirectory("ktox-probe-lua").toFile()
    private val out = StringBuilder()

    private data class Case(val expr: String, val expected: Any?, val decl: String = "")

    private fun c(
        expr: String,
        expected: Any?,
        decl: String = "",
    ) = Case(expr, expected, decl)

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
        }.getOrElse { "!!RUNTIME ${it.message?.take(220)}" }

    /** The `function caseN() ... end` block from [lua], so a DIFF report shows what was emitted. */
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
        cases: List<Case>,
    ) {
        val src = cases.joinToString("\n") { it.decl } + "\n" +
            cases.mapIndexed { i, k -> "fun case$i() = ${k.expr}" }.joinToString("\n")
        val lua = runCatching { transpile(src) }.getOrNull()
        val globals = lua?.let { runCatching { luaGlobals(it) }.getOrNull() }
        if (globals != null) {
            cases.forEachIndexed { i, k -> record(group, k, evalCase(globals, "case$i"), body(lua, "case$i")) }
            return
        }
        cases.forEach { k ->
            val one =
                runCatching { transpile(k.decl + "\nfun case0() = " + k.expr) }.getOrElse {
                    record(group, k, "!!TRANSPILE ${it::class.simpleName}: ${it.message?.take(400)}", "")
                    return@forEach
                }
            val g =
                runCatching { luaGlobals(one) }.getOrElse {
                    record(group, k, "!!LOAD ${it.message?.take(300)}", body(one, "case0"))
                    return@forEach
                }
            record(group, k, evalCase(g, "case0"), body(one, "case0"))
        }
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
        if (k.decl.isNotBlank()) out.append("  decl  : ${k.decl.replace("\n", "\n          ")}\n")
        out.append("  kotlin: $expected\n  lua   : $actual\n")
        if (emitted.isNotBlank()) out.append("  emit  : ${emitted.replace("\n", "\n          ")}\n")
        out.append("\n")
    }

    // ────────────────────────────────────────────────────────────────────────

    private val dataDecls =
        """
        data class P(val x: Int, val y: String)
        data class Q(val items: List<Int>)
        enum class E { A, B }
        class Plain(val x: Int)
        """.trimIndent()

    @Test
    fun equality() {
        probe(
            "eq",
            listOf(
                c("""listOf(1, 2, 3) == listOf(1, 2, 3)""", true),
                c("""listOf(1, 2, 3) == listOf(1, 2)""", false),
                c("""listOf("a") == listOf("a")""", true),
                c("""setOf(1, 2) == setOf(2, 1)""", true),
                c("""mapOf("a" to 1) == mapOf("a" to 1)""", true),
                c("""(1 to 2) == (1 to 2)""", true),
                c("""Triple(1, 2, 3) == Triple(1, 2, 3)""", true),
                c(""""abc" == "abc"""", true),
                c(""""ab" + "c" == "abc"""", true),
                c("""'a' == 'a'""", true),
                c("""P(1, "a") == P(1, "a")""", true, dataDecls),
                c("""P(1, "a") != P(1, "b")""", true, dataDecls),
                c("""listOf(P(1, "a")) == listOf(P(1, "a"))""", true, dataDecls),
                c("""Q(listOf(1, 2)) == Q(listOf(1, 2))""", true, dataDecls),
                c("""mapOf("k" to P(1, "a")) == mapOf("k" to P(1, "a"))""", true, dataDecls),
                c("""E.A == E.A""", true, dataDecls),
                c("""E.A == E.B""", false, dataDecls),
                c("""Plain(1) == Plain(1)""", false, dataDecls),
                c(
                    """nullEq()""",
                    true,
                    "fun nullEq(): Boolean { val a: String? = null; val b: String? = null; return a == b }",
                ),
                c(
                    """nullNeq()""",
                    false,
                    "fun nullNeq(): Boolean { val a: String? = null; val b: String? = \"x\"; return a == b }",
                ),
                c(
                    """boxedEq()""",
                    true,
                    "fun boxedEq(): Boolean { val a: Int? = 1000; val b: Int? = 1000; return a == b }",
                ),
                c(
                    """strIdent()""",
                    "ab" === ("a" + "b"),
                    "fun strIdent(): Boolean { val a: String = \"ab\"; val b: String = \"a\" + \"b\"; return a === b }",
                ),
                c(""""abc".equals("abc")""", true),
                c(""""ABC".equals("abc", ignoreCase = true)""", true),
                c("""listOf(1, 2).contains(2)""", true),
                c("""P(1, "a") in listOf(P(1, "a"))""", true, dataDecls),
                c("""listOf(P(1, "a"), P(1, "a")).distinct().size""", 1, dataDecls),
                c("""listOf(listOf(1), listOf(1)).distinct().size""", 1),
                c("""listOf("a", "b").indexOf("b")""", 1),
                c("""mapOf(P(1, "a") to 5)[P(1, "a")]""", 5, dataDecls),
                c("""setOf(P(1, "a"), P(1, "a")).size""", 1, dataDecls),
                c("""listOf(1, 2) == listOf(1, 2).toList()""", true),
                c("""listOf("a", "b").containsAll(listOf("b"))""", true),
                c(
                    """whenList()""",
                    "hit",
                    "fun whenList(): String = when (listOf(1, 2)) { listOf(1, 2) -> \"hit\"; else -> \"miss\" }",
                ),
            ),
        )
        dump("lua-eq")
    }

    @Test
    fun templates() {
        probe(
            "tmpl",
            listOf(
                c(""""hero ${'$'}name!"""", "hero axe!", """val name = "axe""""),
                c(""""sum ${'$'}{1 + 2}"""", "sum 3"),
                c("""tmplNested()""", "x yes y", """fun tmplNested() = "x ${'$'}{if (true) "yes" else "no"} y""""),
                c(
                    """tmplCall()""",
                    "n 1, 2",
                    """fun tmplCall() = "n ${'$'}{listOf(1, 2).joinToString(", ")}"""",
                ),
                c("""tmplDollar()""", "cost ${'$'}5", """fun tmplDollar() = "cost ${'$'}{'$'}5""""),
                c("""tmplIndex()""", "v 7", """fun tmplIndex() = "v ${'$'}{mapOf("k" to 7)["k"]}""""),
                c("""tmplInTmpl()""", "a b2c d", """fun tmplInTmpl() = "a ${'$'}{"b${'$'}{1 + 1}c"} d""""),
                c("""tmplEscQuote()""", "he said \"hi\" ok", """fun tmplEscQuote() = "he said \"hi\" ok""""),
                c("""tmplQuotedVar()""", "say \"axe\"", """fun tmplQuotedVar() = "say \"${'$'}{"axe"}\""""),
                c("""tmplBraces()""", "{axe}", """fun tmplBraces() = "{${'$'}{"axe"}}""""),
                c("""tmplObj()""", "r=R(a=4)", "data class R(val a: Int)\nfun tmplObj() = \"r=\${R(4)}\""),
                c(""""len ${'$'}{"axe".length}"""", "len 3"),
                c(""""a\tb".length""", 3),
                c(""""a\nb".lines().size""", 2),
                c(
                    """rawQuoted()""",
                    """a "quoted" b""",
                    "fun rawQuoted() = " + "\"\"\"" + """a "quoted" b""" + "\"\"\"",
                ),
                c(
                    """rawDollar()""",
                    "price ${'$'}9",
                    "fun rawDollar() = " + "\"\"\"" + "price \${'\$'}9" + "\"\"\"",
                ),
                c(
                    """rawTemplate()""",
                    "v=axe",
                    "val name = \"axe\"\nfun rawTemplate() = " + "\"\"\"" + "v=\$name" + "\"\"\"",
                ),
                c(
                    """rawIndent()""",
                    "line1\n  line2",
                    "fun rawIndent() = " + "\"\"\"\n    line1\n      line2\n" + "\"\"\"" + ".trimIndent()",
                ),
                c(
                    """marginStr()""",
                    "a\nb",
                    "fun marginStr() = " + "\"\"\"\n    |a\n    |b\n" + "\"\"\"" + ".trimMargin()",
                ),
                c(
                    """rawBackslash()""",
                    """a\nb""",
                    "fun rawBackslash() = " + "\"\"\"" + """a\nb""" + "\"\"\"",
                ),
                c(""""a\\b"""", "a\\b"),
                c(""""tab\there"""", "tab\there"),
                c(""""pct 100%"""", "pct 100%"),
                c(""""nl\nx".length""", 4),
            ),
        )
        dump("lua-tmpl")
    }

    @Test
    fun formatting() {
        probe(
            "fmt",
            listOf(
                c(""""%.2f".format(3.14159)""", "%.2f".format(3.14159)),
                c(""""%d-%s".format(5, "x")""", "%d-%s".format(5, "x")),
                c(""""%5s|".format("a")""", "%5s|".format("a")),
                c(""""%03d".format(7)""", "%03d".format(7)),
                c(""""%s".format(true)""", "%s".format(true)),
                c("""String.format("%.1f", 2.55)""", String.format("%.1f", 2.55)),
                c(""""%s and %s".format("a", "b")""", "%s and %s".format("a", "b")),
            ),
        )
        dump("lua-fmt")
    }

    @Test
    fun splitJoinSubstringReplaceRegex() {
        probe(
            "str",
            listOf(
                c(""""a,b,,c".split(",").joinToString("|")""", "a,b,,c".split(",").joinToString("|")),
                c(""""a1b2c".split("1", "2").joinToString("|")""", "a1b2c".split("1", "2").joinToString("|")),
                c(
                    """"a,b,c".split(",", limit = 2).joinToString("|")""",
                    "a,b,c".split(",", limit = 2).joinToString("|"),
                ),
                c(""""a.b.c".split(".").joinToString("|")""", "a.b.c".split(".").joinToString("|")),
                c(""""a.b".split(".").size""", "a.b".split(".").size),
                c(""",a,".split(",").joinToString("|")""", ",a,".split(",").joinToString("|")),
                c(""""a+b".split("+").joinToString("|")""", "a+b".split("+").joinToString("|")),
                c(""""a1b2".split(Regex("[0-9]")).joinToString("|")""", "a1b2".split(Regex("[0-9]")).joinToString("|")),
                c(""""abc".substring(1)""", "abc".substring(1)),
                c(""""abc".substring(1, 2)""", "abc".substring(1, 2)),
                c(""""a-b-c".replace("-", "+")""", "a-b-c".replace("-", "+")),
                c(""""a-b-c".replace('-', '+')""", "a-b-c".replace('-', '+')),
                c(""""a.b.c".replace(".", "!")""", "a.b.c".replace(".", "!")),
                c(""""a%b".replace("%", "pct")""", "a%b".replace("%", "pct")),
                c(""""aXbXc".replace("X", "%1")""", "aXbXc".replace("X", "%1")),
                c(""""a(b".replace("(", "[")""", "a(b".replace("(", "[")),
                c(""""aaa".replace(Regex("a+"), "X")""", "aaa".replace(Regex("a+"), "X")),
                c(""""a1b22c".replace(Regex("[0-9]+"), "#")""", "a1b22c".replace(Regex("[0-9]+"), "#")),
                c("""Regex("[0-9]+").find("ab123cd")?.value""", Regex("[0-9]+").find("ab123cd")?.value),
                c(
                    """Regex("([a-z]+)([0-9]+)").find("ab12")?.groupValues?.get(2)""",
                    Regex("([a-z]+)([0-9]+)").find("ab12")?.groupValues?.get(2),
                ),
                c("""Regex("a").matches("a")""", Regex("a").matches("a")),
                c("""Regex("a").matches("ab")""", Regex("a").matches("ab")),
                c("""Regex("a+").containsMatchIn("bbaab")""", Regex("a+").containsMatchIn("bbaab")),
                c(""""a1b2".matches(Regex("[a-z0-9]+"))""", "a1b2".matches(Regex("[a-z0-9]+"))),
                c(
                    """Regex("[0-9]+").findAll("a1b22").map { it.value }.joinToString(",")""",
                    Regex("[0-9]+").findAll("a1b22").map { it.value }.joinToString(","),
                ),
                c("""listOf("a", "b").joinToString(", ", "[", "]")""", listOf("a", "b").joinToString(", ", "[", "]")),
                c(
                    """listOf(1, 2, 3).joinToString(limit = 2, truncated = "..")""",
                    listOf(1, 2, 3).joinToString(limit = 2, truncated = ".."),
                ),
                c("""listOf(1, 2).joinToString("-") { "v${'$'}it" }""", listOf(1, 2).joinToString("-") { "v$it" }),
            ),
        )
        dump("lua-str")
    }

    @Test
    fun charsAndBuilders() {
        probe(
            "char",
            listOf(
                c(""""abc"[1].toString()""", "abc"[1].toString()),
                c(""""abc".first().toString()""", "abc".first().toString()),
                c(""""abc".last().toString()""", "abc".last().toString()),
                c("""'a'.code""", 'a'.code),
                c("""'a'.isDigit()""", 'a'.isDigit()),
                c("""'5'.isDigit()""", '5'.isDigit()),
                c("""'5'.digitToInt()""", '5'.digitToInt()),
                c("""'a'.uppercaseChar().toString()""", 'a'.uppercaseChar().toString()),
                c("""('a' + 1).toString()""", ('a' + 1).toString()),
                c("""('z' - 'a')""", ('z' - 'a')),
                c(""""abc".map { it.code }.joinToString(",")""", "abc".map { it.code }.joinToString(",")),
                c(""""a1b".filter { it.isDigit() }""", "a1b".filter { it.isDigit() }),
                c(""""abc".count { it != 'b' }""", "abc".count { it != 'b' }),
                c("""('a'..'e').joinToString("")""", ('a'..'e').joinToString("")),
                c(""""abc".reversed()""", "abc".reversed()),
                c(""""aXbXc".indexOf('X')""", "aXbXc".indexOf('X')),
                c(""""abc".contains('b')""", "abc".contains('b')),
                c(""""abc".toCharArray().size""", "abc".toCharArray().size),
                c(""""abc".any { it == 'b' }""", "abc".any { it == 'b' }),
                c(
                    """sb()""",
                    "a1c",
                    "fun sb(): String { val b = StringBuilder(); b.append(\"a\"); b.append(1); " +
                        "b.append('c'); return b.toString() }",
                ),
                c("""sbLen()""", 3, "fun sbLen(): Int { val b = StringBuilder(\"abc\"); return b.length }"),
                c("""sbRev()""", "cba", "fun sbRev(): String = StringBuilder(\"abc\").reverse().toString()"),
                c(
                    """sbInsert()""",
                    "abc",
                    "fun sbInsert(): String { val b = StringBuilder(\"ac\"); b.insert(1, \"b\"); return b.toString() }",
                ),
                c(
                    """sbDelete()""",
                    "ac",
                    "fun sbDelete(): String { val b = StringBuilder(\"abc\"); b.deleteCharAt(1); " +
                        "return b.toString() }",
                ),
                c(
                    """sbChain()""",
                    "ab",
                    "fun sbChain(): String = StringBuilder().append(\"a\").append(\"b\").toString()",
                ),
                c("""built()""", "x2", "fun built(): String = buildString { append(\"x\"); append(2) }"),
            ),
        )
        dump("lua-char")
    }

    @Test
    fun miscSurface() {
        probe(
            "misc",
            listOf(
                c(""""abc".padStart(5, '.')""", "abc".padStart(5, '.')),
                c(""""abc".padEnd(5, '.')""", "abc".padEnd(5, '.')),
                c(""""ab".repeat(3)""", "ab".repeat(3)),
                c(""""  a  ".trim()""", "  a  ".trim()),
                c(""""xxaxx".trim('x')""", "xxaxx".trim('x')),
                c(""""Abc".uppercase()""", "Abc".uppercase()),
                c(""""Abc".lowercase()""", "Abc".lowercase()),
                c(""""abc".compareTo("abd")""", "abc".compareTo("abd")),
                c("""("abc" < "abd")""", ("abc" < "abd")),
                c(""""abc".startsWith("AB", ignoreCase = true)""", "abc".startsWith("AB", ignoreCase = true)),
                c(""""abcabc".indexOf("c", 3)""", "abcabc".indexOf("c", 3)),
                c(""""abcabc".lastIndexOf("c")""", "abcabc".lastIndexOf("c")),
                c(""""abcdef".chunked(2).joinToString("|")""", "abcdef".chunked(2).joinToString("|")),
                c(""""abcdef".windowed(2, 2).joinToString("|")""", "abcdef".windowed(2, 2).joinToString("|")),
                c(""""abc".take(2)""", "abc".take(2)),
                c(""""abc".drop(1)""", "abc".drop(1)),
                c(""""abc".takeLast(2)""", "abc".takeLast(2)),
                c(""""abc".isEmpty()""", "abc".isEmpty()),
                c(""""abc".firstOrNull()?.toString()""", "abc".firstOrNull()?.toString()),
                c(""""".firstOrNull()?.toString()""", "".firstOrNull()?.toString()),
                c(""""abc".getOrNull(5)?.toString()""", "abc".getOrNull(5)?.toString()),
                c(""""12".toInt()""", "12".toInt()),
                c(""""abc".length""", "abc".length),
                c(""""abc".indexOf("z")""", "abc".indexOf("z")),
                c(""""ABC".replaceFirstChar { it.lowercase() }""", "ABC".replaceFirstChar { it.lowercase() }),
                c("""3.14.toString()""", 3.14.toString()),
                c("""(1.0).toString()""", (1.0).toString()),
                c("""(1.0 / 3.0).toString()""", (1.0 / 3.0).toString()),
                c("""100000000.0.toString()""", 100000000.0.toString()),
                c("""(0.1 + 0.2).toString()""", (0.1 + 0.2).toString()),
                c("""listOf(1, 2).toString()""", listOf(1, 2).toString()),
                c("""mapOf("a" to 1).toString()""", mapOf("a" to 1).toString()),
                c("""true.toString()""", true.toString()),
                c("""(null as String?).toString()""", (null as String?).toString()),
                c("""1.toString()""", 1.toString()),
                c("""(2 + 3).toString()""", (2 + 3).toString()),
                c(""""x" + 1""", "x" + 1),
                c(""""x" + 1.5""", "x" + 1.5),
                c(""""x" + true""", "x" + true),
                c(""""x" + null""", "x" + null),
                c(""""x" + listOf(1, 2)""", "x" + listOf(1, 2)),
                c(""""x" + 'c'""", "x" + 'c'),
            ),
        )
        dump("lua-misc")
    }

    private fun dump(name: String) {
        val dir =
            File(
                "C:\\Users\\ellac\\AppData\\Local\\Temp\\claude\\D--w-pocket2\\" +
                    "55fc3814-e9d2-4813-98d3-08e6180a9f0d\\scratchpad",
            )
        dir.mkdirs()
        File(dir, "$name.txt").writeText(if (out.isEmpty()) "(no divergences)\n" else out.toString())
        out.clear()
    }
}
