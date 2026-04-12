package com.isycat.ktox.js

import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Tests all NativeName-on-constructor-param access patterns across JS */
class NativeNameCtorParamTest {
    private fun transpile(src: String): String {
        val dir = Files.createTempDirectory("nn-ctor").toFile()
        val file = File(dir, "Test.kt").apply { writeText(src.trimIndent()) }
        return KotlinToJsTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    @Test fun `bare access in class method`() {
        val js = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
) {
    fun reset() {
        id = "default"
        println(id)
    }
}
""")
        println("=== bare in method ==="); println(js); println("===")
    }

    @Test fun `qualified access on local var`() {
        val js = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
)
fun test(p: Panel) {
    p.id = "abc"
    println(p.id)
}
""")
        println("=== qualified on typed param ==="); println(js); println("===")
    }

    @Test fun `qualified access on inferred var`() {
        val js = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
)
fun test() {
    val p = Panel("abc")
    p.id = "xyz"
    println(p.id)
}
""")
        println("=== qualified on inferred var ==="); println(js); println("===")
    }

    @Test fun `constructor body field init`() {
        val js = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
)
""")
        println("=== constructor body ==="); println(js); println("===")
    }
}
