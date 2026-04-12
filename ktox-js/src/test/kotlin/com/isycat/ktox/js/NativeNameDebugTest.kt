package com.isycat.ktox.js

import org.junit.Test
import java.io.File
import java.nio.file.Files

class NativeNameDebugTest {
    @Test
    fun `debug NativeName in also lambda`() {
        val dir = Files.createTempDirectory("nn-debug").toFile()
        val file = File(dir, "Test.kt").apply { writeText("""
import com.isycat.ktox.annotations.NativeName

class Cat(
    @get:NativeName("GetCatName")
    @set:NativeName("SetCatName")
    var name: String,
) {
    companion object {
        fun isCute(cat: Cat): Boolean = true
    }
}

fun test() {
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }
    val allCute = sequenceOf(Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }).all(Cat.Companion::isCute)
}
""".trimIndent()) }
        val js = KotlinToJsTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
        println("=== OUTPUT ===")
        println(js)
        println("=== END ===")
    }
}
