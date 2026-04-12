package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.KotlinToCppTranspiler
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CppCtorParamTest {
    private fun transpile(src: String): String {
        val dir = Files.createTempDirectory("cpp-ctor").toFile()
        val file = File(dir, "Test.kt").apply { writeText(src.trimIndent()) }
        return KotlinToCppTranspiler().use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    @Test fun `bare access in class method`() {
        val cpp = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(
    @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
) {
    fun reset() { id = "default"; println(id) }
}
""")
        println("=== C++ bare in method ==="); println(cpp); println("===")
    }

    @Test fun `qualified access on typed param`() {
        val cpp = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
fun test(p: Panel) { p.id = "abc"; println(p.id) }
""")
        println("=== C++ qualified typed ==="); println(cpp); println("===")
    }

    @Test fun `qualified access on inferred var`() {
        val cpp = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
fun test() { val p = Panel("abc"); p.id = "xyz"; println(p.id) }
""")
        println("=== C++ qualified inferred ==="); println(cpp); println("===")
    }

    @Test fun `constructor body`() {
        val cpp = transpile("""
import com.isycat.ktox.annotations.NativeName
class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
""")
        println("=== C++ constructor ==="); println(cpp); println("===")
    }
}
