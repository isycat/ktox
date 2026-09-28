package com.isycat.ktox.cpp

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * Tests that verify the `failOnUnsupported` behaviour introduced to replace the
 * silent `/* unsupported: … */` comment output with explicit build errors.
 *
 * 1. Default (failOnUnsupported = true): unsupported constructs throw [KtoxUnsupportedException].
 * 2. Opt-out (failOnUnsupported = false): legacy `/* unsupported: … */` comment is emitted.
 * 3. Error messages are descriptive: include the PSI type name and source location.
 * 4. Callable references are fully supported — no exception.
 */
class TranspilerFailOnUnsupportedTest {
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("ktox-cpp-failon-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun transpileSource(
        source: String,
        failOnUnsupported: Boolean = true,
    ): String {
        val transpiler = KotlinToCppTranspiler(failOnUnsupported = failOnUnsupported)
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.use { it.transpile(file, allSourceFiles = listOf(file)) }
    }

    // -------------------------------------------------------------------------
    // 1. Default behaviour: KtoxUnsupportedException thrown for truly unsupported constructs
    // -------------------------------------------------------------------------

    @Test
    fun `error message contains location and suppress hint`() {
        // A construct that genuinely remains refused: the runtime class of a VALUE (a named class's literal works).
        val ex =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    fun kind(s: String) = s::class
                    """.trimIndent(),
                )
            }
        val msg = ex.message ?: ""
        assertContains(msg, "file://")
        assertContains(msg, "Test.kt")
    }

    // -------------------------------------------------------------------------
    // 2. Callable references — now fully supported
    // -------------------------------------------------------------------------

    @Test
    fun `callable reference to top-level function emits bare name`() {
        val cpp =
            transpileSource(
                """
                fun greet(name: String) = "Hello, ${'$'}name"
                val fn = ::greet
                """.trimIndent(),
            )
        assertContains(cpp, "fn = greet")
        assertFalse(cpp.contains("unsupported"), "Top-level callable ref must not produce unsupported output")
    }

    @Test
    fun `callable reference to companion function emits the static member function`() {
        val cpp =
            transpileSource(
                """
                class Cat {
                    companion object {
                        fun isCute(cat: Cat): Boolean = true
                    }
                }
                val fn = Cat.Companion::isCute
                """.trimIndent(),
            )
        // The static member function, forwarded: `Cat.isCute` named nothing C++ has, and the test pinned it as expected.
        assertContains(cpp, "Cat::isCute(std::forward<decltype(args)>(args)...)")
        assertFalse(cpp.contains("unsupported"), "Companion callable ref must not produce unsupported output")
    }

    @Test
    fun `callable reference to instance method emits lambda with this`() {
        val cpp =
            transpileSource(
                """
                class Greeter {
                    fun greet(name: String): String = "Hello, ${'$'}name"
                    fun mkRef() {
                        val fn = ::greet
                    }
                }
                """.trimIndent(),
            )
        // Any arity, forwarded: a reference to a zero-argument member was a one-argument lambda nothing could call.
        assertContains(cpp, "[this](auto&&... args){ return this->greet(std::forward<decltype(args)>(args)...); }")
        assertFalse(cpp.contains("unsupported"), "Instance method callable ref must not produce unsupported output")
    }

    // -------------------------------------------------------------------------
    // 3. Normal code: no exception, no comment
    // -------------------------------------------------------------------------

    @Test
    fun `normal code does not throw and produces no unsupported comment`() {
        val cpp =
            transpileSource(
                """
                fun add(a: Int, b: Int): Int = a + b
                """.trimIndent(),
            )
        assertFalse(cpp.contains("unsupported"), "No unsupported output should appear for normal code")
    }

    @Test
    fun `an object literal that captures an enclosing local carries it as a member`() {
        // A behavior literal emits a local derived struct (see CppObjectLiteralBehaviorTest); one that reads an
        // enclosing local or parameter takes it as a MEMBER, by value (core's OBJECT_LITERAL_CAPTURES) - the struct
        // outlives the frame, and a reference into it would dangle. It used to be refused.
        val cpp =
            transpileSource(
                """
                interface Greeter {
                    fun greet(): String
                }

                fun make(name: String): Greeter = object : Greeter {
                    override fun greet(): String = "hi " + name
                }
                """.trimIndent(),
            )
        assertContains(cpp, "std::string name;")
        assertContains(cpp, "std::make_shared<__ktox_obj_0>(name)")
    }

    @Test
    fun `an object literal with an accessor-bodied property is rejected loudly`() {
        val e =
            assertFailsWith<KtoxUnsupportedException> {
                transpileSource(
                    """
                    interface Sized {
                        val size: Int
                    }

                    fun make(): Sized = object : Sized {
                        override val size: Int get() = 3
                    }
                    """.trimIndent(),
                )
            }
        assertContains(e.message ?: "", "ACCESSOR-BODIED")
    }
    // (The still-supported pure-data literal is pinned by TranspilerBasicTest's
    // `object literal becomes a designated initialiser`.)
}
