package com.isycat.ktox.cpp

import com.isycat.ktox.cpp.KotlinToCppTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests that @get:NativeName / @set:NativeName on primary constructor parameters are
 * applied correctly in all C++ access patterns:
 *  1. constructor body initialization (method call, no backing field)
 *  2. bare access inside a class method (this->X)
 *  3. qualified access via a typed parameter
 *  4. qualified access via a locally-inferred variable
 */
class CppCtorParamTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("nn-ctor-cpp").toFile()
    }

    @After fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpile(src: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(src.trimIndent()) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `constructor body uses NativeName setter call not init-list field`() {
        val cpp = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
        """)
        assertContains(
            cpp,
            """
            |    Panel(std::string id) {
            |        this->SetId(id);
            |    }
            """.trimMargin().trim(),
        )
        assertFalse(cpp.contains(": id(id)"), "Must not use init-list for NativeName setter params")
        assertFalse(cpp.contains("std::string id;"), "Must not declare backing field for NativeName setter params")
    }

    @Test
    fun `bare access in class method uses NativeName getter and setter`() {
        val cpp = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String) {
                fun reset() { id = "default"; println(id) }
            }
        """)
        assertContains(cpp, "this->SetId(\"default\");")
        assertContains(cpp, "this->GetId()")
    }

    @Test
    fun `qualified access on typed function parameter uses NativeName`() {
        val cpp = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test(p: Panel) { p.id = "abc"; println(p.id) }
        """)
        assertContains(cpp, "p->SetId(\"abc\");")
        assertContains(cpp, "p->GetId()")
    }

    @Test
    fun `qualified access on inferred local variable uses NativeName`() {
        val cpp = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test() { val p = Panel("abc"); p.id = "xyz"; println(p.id) }
        """)
        assertContains(cpp, "p->SetId(\"xyz\");")
        assertContains(cpp, "p->GetId()")
    }
}
