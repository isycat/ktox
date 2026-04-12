package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class AlsoNativeNameTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-also-nn-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `also block with NativeName qualified access`() {
        val file = File(tempDir, "Test.kt").apply {
            writeText("""
import com.isycat.ktox.annotations.NativeName

class Cat(
    @get:NativeName("GetCatName")
    @set:NativeName("SetCatName")
    var name: String,
)

fun main() {
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }
}
""".trimIndent())
        }
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        println("=== ALSO OUTPUT ===\n$js\n=== END ===")
    }
    
    @Test
    fun `sequenceOf with also block and NativeName`() {
        val file = File(tempDir, "Test2.kt").apply {
            writeText("""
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

fun main() {
    val allCute = sequenceOf(
        Cat("teacup").also {
            it.name = "teacup"
            println(it.name)
        }
    ).all(Cat.Companion::isCute)
}
""".trimIndent())
        }
        val js = transpiler.transpile(file, allSourceFiles = listOf(file))
        println("=== SEQUENCEOF ALSO OUTPUT ===\n$js\n=== END ===")
    }
}
