package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains

/**
 * Tests that @get:NativeName / @set:NativeName on primary constructor parameters are
 * applied correctly in all JS access patterns:
 *  1. constructor body initialization
 *  2. bare access inside a class method (this.X)
 *  3. qualified access via a typed parameter
 *  4. qualified access via a locally-inferred variable
 */
class NativeNameCtorParamTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("nn-ctor-js").toFile()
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
    fun `constructor body uses NativeName setter call not field assign`() {
        val js = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(
                @get:NativeName("GetId") @set:NativeName("SetId") var id: String,
            )
        """)
        assertContains(
            js,
            """
            class Panel {
                constructor(id) {
                    this.SetId(id);
                }
                toString() { return "Panel"; }
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `bare access in class method uses NativeName getter and setter`() {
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
        assertContains(
            js,
            """
            class Panel {
                constructor(id) {
                    this.SetId(id);
                }
                reset() {
                    this.SetId("default");
                    console.log(this.GetId());
                }
                toString() { return "Panel"; }
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `qualified access on typed function parameter uses NativeName`() {
        val js = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test(p: Panel) {
                p.id = "abc"
                println(p.id)
            }
        """)
        assertContains(
            js,
            """
            function test(p) {
                p.SetId("abc");
                console.log(p.GetId());
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `qualified access on inferred local variable uses NativeName`() {
        val js = transpile("""
            import com.isycat.ktox.annotations.NativeName
            class Panel(@get:NativeName("GetId") @set:NativeName("SetId") var id: String)
            fun test() {
                val p = Panel("abc")
                p.id = "xyz"
                println(p.id)
            }
        """)
        assertContains(
            js,
            """
            function test() {
                const p = new Panel("abc");
                p.SetId("xyz");
                console.log(p.GetId());
            }
            """.trimIndent().trim(),
        )
    }
}
