package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * pocket2 KTOX-ISSUES #228, the JS face: nested scoping is erased at emission but a qualified
 * reference emitted as written, so `Outer.Nested.X` indexed a member the emitted object never had
 * — undefined, silently, in the target where property misses do not even throw.
 */
class JsNestedClassifierReferenceTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-nested-classifier-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    private fun transpileAll(vararg sources: Pair<String, String>): List<String> {
        val files = sources.map { (name, text) -> File(tempDir, name).apply { writeText(text.trimIndent()) } }
        return files.map { transpiler.transpile(it, allSourceFiles = files) }
    }

    @Test
    fun `a cross-file reference to an object-nested enum flattens to the emitted binding`() {
        val (holder, user) =
            transpileAll(
                "Holder.kt" to
                    """
                    object Holder {
                        enum class Verdict(val wire: String) {
                            YES("y"),
                            NO("n"),
                        }
                    }
                    """,
                "User.kt" to
                    """
                    fun approve(v: Holder.Verdict): Boolean = v == Holder.Verdict.YES

                    fun wireOf(v: Holder.Verdict): String = v.wire
                    """,
            )
        // The DECLARATION half: the nested enum must actually emit a flat binding to land on.
        assertContains(holder, "const Verdict", message = "the nested enum must emit:\n$holder")
        assertFalse(user.contains("Holder.Verdict"), "the qualifier must flatten:\n$user")
        assertContains(user, "Verdict.YES", message = "the entry read reaches the flat binding:\n$user")
        assertContains(user, "Verdict.__ktox_prop_wire[", message = "ctor-prop reads route via sidecar:\n$user")
    }

    @Test
    fun `an enum ENTRY read is not mistaken for a nested classifier`() {
        val (js) =
            transpileAll(
                "Weather.kt" to
                    """
                    enum class Weather(val wire: String) {
                        SUN("sun"),
                        RAIN("rain"),
                    }

                    fun sunny(w: Weather): Boolean = w == Weather.SUN
                    """,
            )
        assertContains(js, "Weather.SUN", message = "the entry keeps its enum qualifier:\n$js")
        assertTrue(
            !Regex("""(?m)===\s*SUN\b""").containsMatchIn(js),
            "a bare entry name means the qualifier was wrongly stripped:\n$js",
        )
    }
}
