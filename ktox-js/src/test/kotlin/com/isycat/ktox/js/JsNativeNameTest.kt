package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class JsNativeNameTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-nativename-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileSource(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, allSourceFiles = listOf(file))
    }

    @Test
    fun `NativeName on function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            fun activateGameUI() {}

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(
            js,
            """
            function use() {
                GameUI_ActivateGameUI();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on external function renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("GameUI_ActivateGameUI")
            external fun activateGameUI()

            fun use() {
                activateGameUI()
            }
            """.trimIndent(),
        )
        // The call site should use the native name.
        assertContains(
            js,
            """
            function use() {
                GameUI_ActivateGameUI();
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName renames function declaration`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("nativeGetHealth")
            fun getHealth(): Int {
                return 100
            }
            """.trimIndent(),
        )
        // The declaration uses the native name.
        assertContains(
            js,
            """
            function nativeGetHealth() {
                return 100;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on class renames the class`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("CDOTABaseNPC")
            class Hero(val health: Int)
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            class CDOTABaseNPC {
                constructor(health) {
                    this.health = health;
                }
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("class Hero"), "Original class name must not appear")
    }

    @Test
    fun `ReplaceReferencesWithLiteral suppresses declaration and replaces references`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral

            @ReplaceReferencesWithLiteral("GameEvents.Subscribe")
            val gameEventsSubscribe: Any = TODO()

            fun use() {
                val fn = gameEventsSubscribe
            }
            """.trimIndent(),
        )
        // Reference should be inlined as the literal value.
        assertContains(
            js,
            """
            function use() {
                const fn = GameEvents.Subscribe;
            }
            """.trimIndent(),
        )
        // The `const gameEventsSubscribe = ...` declaration should NOT appear.
        assertFalse(js.contains("const gameEventsSubscribe"), "Declaration must be suppressed")
    }

    @Test
    fun `NativeName get on classpath property uses getter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    val h = b.health
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                const h = b.GetHealth();
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not access field directly")
    }

    @Test
    fun `NativeName set on classpath property uses setter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    b.health = 200
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                b.SetHealth(200);
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not assign field directly")
    }

    @Test
    fun `NativeName compound plusAssign on classpath property uses getter and setter`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(b: Base) {
                    b.health += 25
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(b) {
                b.SetHealth(b.GetHealth() + 25);
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("b.health"), "Should not access field directly in compound assign")
    }

    @Test
    fun `NativeName on classpath interface property uses getter function`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun test(h: CScriptHeroList) {
                    val p = h.potato
                    val p2 = h.potato2
                    h.potato2 = "new"
                    val p3 = h.potato3
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(
            js,
            """
            function test(h) {
                const p = h.GetPotato();
                const p2 = h.GetPotato2();
                h.SetPotato2("new");
                const p3 = h.potato3;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on explicit lambda parameter property uses native name`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import js.Base
                fun test(items: List<Base>) {
                    items.forEach { b: Base ->
                        val h = b.health
                    }
                }
                """.trimIndent()
            )
        }
        val js = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))
        assertContains(js, "b.GetHealth()")
        assertFalse(js.contains("b.health"), "Should use GetHealth() inside lambda")
    }
}
