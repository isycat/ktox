package com.isycat.ktox.cpp

import org.junit.Test
import java.io.File
import java.nio.file.Files

class GetActualOutputTest {
    val transpiler = KotlinToCppTranspiler()
    val tempDir = Files.createTempDirectory("ktox-out").toFile()

    fun t(name: String, source: String): String {
        val f = File(tempDir, "$name.kt").apply { writeText(source.trimIndent()) }
        return transpiler.transpile(f)
    }

    @Test fun getAll() {
        println("\n=== let explicit param ===")
        println(t("t1", "fun test(n: Int): Int { return n.let { x -> x * 2 } }"))
        println("\n=== also ===")
        println(t("t2", "fun test(n: Int): Int { return n.also { println(it) } }"))
        println("\n=== apply ===")
        println(t("t3", "class Counter { var count: Int = 0 }\nfun test(): Counter { var c = Counter(); c.apply { count = 5 }; return c }"))
        println("\n=== run ===")
        println(t("t4", "fun test(): Int { return run { 42 } }"))
        println("\n=== takeIf ===")
        println(t("t5", "fun test(n: Int) { val result = n.takeIf { it > 0 } }"))
        println("\n=== repeat literal ===")
        println(t("t6", "fun test() { repeat(3) { println(\"tick\") } }"))
        println("\n=== forEach explicit ===")
        println(t("t7", "fun printAll(items: List<String>) { items.forEach { s -> println(s) } }"))
        println("\n=== object singleton ===")
        println(t("t8", "object Singleton { val value = 42 }"))
        println("\n=== sealed class ===")
        println(t("t9", "sealed class Result { fun isSuccess(): Boolean = false }"))
        println("\n=== destructuring underscore ===")
        println(t("t10", "fun test(p: Pair<Int, String>) { val (first, _) = p; println(first) }"))
        println("\n=== namespace ===")
        println(t("t11", "package com.example\nfun foo() {}"))
        println("\n=== forEach implicit ===")
        println(t("t12", "fun printAll(items: List<Int>) { items.forEach { println(it) } }"))
        println("\n=== map implicit ===")
        println(t("t13", "fun doubled(items: List<Int>): List<Int> { return items.map { it * 2 } }"))
        println("\n=== filter ===")
        println(t("t14", "fun positives(items: List<Int>): List<Int> { return items.filter { it > 0 } }"))
        println("\n=== any ===")
        println(t("t15", "fun hasPositive(items: List<Int>): Boolean { return items.any { it > 0 } }"))
        println("\n=== all ===")
        println(t("t16", "fun allPositive(items: List<Int>): Boolean { return items.all { it > 0 } }"))
        println("\n=== none ===")
        println(t("t17", "fun noneNegative(items: List<Int>): Boolean { return items.none { it < 0 } }"))
        transpiler.close()
        tempDir.deleteRecursively()
    }
}
