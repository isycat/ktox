package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.KotlinToCppTranspiler
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CppNativeNameDebugTest {
    @Test
    fun `NativeName on constructor param in also lambda`() {
        val dir = Files.createTempDirectory("cpp-nn-debug").toFile()
        val file = File(dir, "Test.kt").apply { writeText("""
import com.isycat.ktox.annotations.NativeName

class Cat(
    @get:NativeName("GetCatName")
    @set:NativeName("SetCatName")
    var name: String,
)

fun test() {
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }
}
""".trimIndent()) }
        val cpp = KotlinToCppTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
        println("=== CPP OUTPUT ===")
        println(cpp)
        println("=== END ===")
    }
}
