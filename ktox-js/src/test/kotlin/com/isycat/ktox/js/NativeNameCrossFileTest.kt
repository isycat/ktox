package com.isycat.ktox.js

import org.junit.Test
import java.io.File
import java.nio.file.Files

class NativeNameCrossFileTest {
    @Test
    fun `NativeName in also lambda - Cat in separate file`() {
        val dir = Files.createTempDirectory("nn-xfile").toFile()
        // Cat defined in one file
        val catFile = File(dir, "Cat.kt").apply { writeText("""
package com.example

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
""".trimIndent()) }
        // usage in another file
        val useFile = File(dir, "Use.kt").apply { writeText("""
package com.example

fun test() {
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }
}
""".trimIndent()) }
        val js = KotlinToJsTranspiler().use {
            it.transpile(useFile, allSourceFiles = listOf(catFile, useFile))
        }
        println("=== USE.JS ===")
        println(js)
        println("=== END ===")
    }
}
