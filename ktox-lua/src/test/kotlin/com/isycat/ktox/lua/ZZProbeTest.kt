package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class ZZProbeTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-probe").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            return transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    @Test
    fun probe() {
        val cases =
            listOf(
                "m01" to "fun m01(a: Int, b: Int) = a % b",
                "m02" to "fun m02(x: Double) = x.toInt()",
                "m03" to "fun m03() = Int.MAX_VALUE",
                "m04" to "fun m04(x: Double) = x.isNaN()",
                "m05" to "fun m05(x: Double) = x.absoluteValue",
                "m06" to "fun m06(x: Double) = x.nextUp()",
                "m07" to "fun m07(a: Int, b: Int) = a.rem(b)",
                "m08" to "fun m08(a: Int, b: Int) = a.mod(b)",
                "m09" to "fun m09(a: Int, b: Int) = a.and(b)",
                "m10" to "fun m10(x: Int) = x.toChar()",
                "m11" to "fun m11(x: Int) = x.coerceIn(0..10)",
                "m12" to "fun m12(x: Int) = x.toString(2)",
                "c01" to "fun c01(c: Char) = c.code",
                "c02" to "fun c02() = 'a'.code",
                "c03" to "fun c03(c: Char) = c + 1",
                "c04" to "fun c04(c: Char) = c - 'a'",
                "c05" to "fun c05(c: Char) = c.isDigit()",
                "c06" to "fun c06(c: Char) = c.uppercaseChar()",
                "c07" to "fun c07(c: Char) = c.digitToInt()",
                "c08" to "fun c08() { for (ch in 'a'..'z') println(ch) }",
                "c09" to "fun c09(c: Char) = c in 'a'..'z'",
                "s01" to "fun s01(s: String) = s.count { it == '_' }",
                "s02" to "fun s02(s: String) { for (ch in s) println(ch) }",
                "s03" to "fun s03(s: String) = s.indices",
                "s04" to "fun s04(s: String) = s.lastIndex",
                "s05" to "fun s05(s: String) = s.startsWith(\"A\", ignoreCase = true)",
                "s06" to "fun s06(s: String) = s.replace(newValue = \"b\", oldValue = \"a\")",
                "s07" to "fun s07(s: String) = s.padStart(padChar = '0', length = 5)",
                "s08" to "fun s08(s: String) = s.substring(endIndex = 3, startIndex = 1)",
                "s09" to "fun s09(s: String) = s.split(\",\", \";\")",
                "s10" to "fun s10(s: String) = s.split(\"_\", limit = 2)",
                "s11" to "fun s11(s: String) = s.trim { it == '_' }",
                "s12" to "fun s12(s: String) = s.takeLast(3)",
                "s13" to "fun s13(s: String) = s.dropLast(3)",
                "s14" to "fun s14(s: String) = s.compareTo(\"x\")",
                "s15" to "fun s15(s: String) = s.filter { it != '_' }",
                "s16" to "fun s16(s: String) = s.toIntOrNull()",
                "s17" to "fun s17(s: String) = s.toInt(16)",
                "s18" to "fun s18(s: String) = s.substring(1..3)",
                "s19" to "fun s19(s: String) = s.getOrElse(1) { 'D' }",
                "s20" to "fun s20(s: String) = s.reversed()",
                "s21" to "fun s21(s: String) = s.ifBlank { \"x\" }",
                "s22" to "fun s22(s: String) = s.prependIndent(\"  \")",
                "s23" to "fun s23(chars: CharArray) = String(chars)",
                "s24" to "fun s24() = charArrayOf('a', 'b')",
                "s25" to "fun s25(n: Int) = String.format(\"%d\", n)",
                "s26" to "fun s26(b: StringBuilder) = b.append(\"x\")",
                "s27" to "fun s27() = buildString { append(\"x\") }",
                "s28" to "fun s28(s: String) = s.hashCode()",
                "s29" to "fun s29(s: String) = s.replace(Regex(\"[0-9]\"), \"#\")",
                "s30" to "fun s30(s: String) = s.toRegex()",
                "s31" to "fun s31(s: String) = s.subSequence(0, 2)",
                "s32" to "fun s32(s: String) = s.replaceFirstChar { it.uppercase() }",
                "s33" to "fun s33(s: String) = s.lines()",
                "s34" to "fun s34(s: String) = s.any { it == '_' }",
                "s35" to "fun s35(s: String) = s.map { it }",
                "f01" to "fun f01(a: Double) = a.toString()",
                "f02" to "fun f02(a: Double) = \"v \$a\"",
                "f03" to "fun f03(m: Map<String, Int>, k: String) = (m[k] ?: 0) / 2",
            )
        val sb = StringBuilder()
        for ((label, src) in cases) {
            val out =
                try {
                    transpile(src).lineSequence().filterNot {
                        it.startsWith("require(") || it.isBlank() || it.startsWith("--")
                    }.joinToString(" | ")
                } catch (e: Throwable) {
                    "THROWS: ${e::class.simpleName}: ${e.message?.take(200)}"
                }
            sb.append("PROBE $label :: $out\n")
        }
        File(System.getProperty("java.io.tmpdir"), "ktox-lua-probe.txt").writeText(sb.toString())
    }
}
