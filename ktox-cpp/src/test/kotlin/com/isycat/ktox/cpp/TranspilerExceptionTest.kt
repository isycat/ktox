package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for C++ exception handling transpilation:
 *   - `throw ExceptionType(msg)` → `throw cpp_type(msg);`
 *   - `try { } catch (e: ExType) { }` → C++ native try/catch with mapped exception types
 *   - `try { } catch { } finally { }` → RAII ScopeGuard wrapping the try/catch
 *   - `try { } finally { }` (no catch) → RAII ScopeGuard with direct body
 *   - `e.message` → `e.message()`
 */
class TranspilerExceptionTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-exc-test").toFile()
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

    // -------------------------------------------------------------------------
    // 1. throw expressions
    // -------------------------------------------------------------------------

    @Test
    fun `throw RuntimeException maps to the runtime's RuntimeException`() {
        val cpp = transpileSource(
            """
            fun fail(msg: String): Nothing {
                throw RuntimeException(msg)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            [[noreturn]] void fail(std::string msg) {
                throw ktox::RuntimeException(msg);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IllegalArgumentException maps to the runtime's IllegalArgumentException`() {
        val cpp = transpileSource(
            """
            fun fail(msg: String): Nothing {
                throw IllegalArgumentException(msg)
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            [[noreturn]] void fail(std::string msg) {
                throw ktox::IllegalArgumentException(msg);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IllegalStateException maps to the runtime's IllegalStateException`() {
        val cpp = transpileSource(
            """
            fun fail(): Nothing {
                throw IllegalStateException("bad state")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            [[noreturn]] void fail() {
                throw ktox::IllegalStateException("bad state");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IndexOutOfBoundsException maps to the runtime's IndexOutOfBoundsException`() {
        val cpp = transpileSource(
            """
            fun fail(): Nothing {
                throw IndexOutOfBoundsException("out of range")
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            [[noreturn]] void fail() {
                throw ktox::IndexOutOfBoundsException("out of range");
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 2. try-catch (no finally)
    // -------------------------------------------------------------------------

    @Test
    fun `try-catch maps to C++ try-catch with exception type mapping`() {
        val cpp = transpileSource(
            """
            fun test(): String {
                try {
                    throw RuntimeException("error")
                } catch (e: RuntimeException) {
                    return "caught"
                }
                return "no exception"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                try {
                    throw ktox::RuntimeException("error");
                }
                catch (ktox::RuntimeException& e) {
                    return "caught";
                }
                return "no exception";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `catch Exception maps to the runtime's Exception`() {
        val cpp = transpileSource(
            """
            fun test(): String {
                try {
                    throw RuntimeException("error")
                } catch (e: Exception) {
                    return "caught"
                }
                return "no exception"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                try {
                    throw ktox::RuntimeException("error");
                }
                catch (ktox::Exception& e) {
                    return "caught";
                }
                return "no exception";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `multiple catch clauses emitted in order with correct types`() {
        val cpp = transpileSource(
            """
            fun test(): String {
                try {
                    throw IllegalArgumentException("bad arg")
                } catch (e: IllegalArgumentException) {
                    return "illegal"
                } catch (e: Exception) {
                    return "other"
                }
                return "none"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                try {
                    throw ktox::IllegalArgumentException("bad arg");
                }
                catch (ktox::IllegalArgumentException& e) {
                    return "illegal";
                }
                catch (ktox::Exception& e) {
                    return "other";
                }
                return "none";
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. e.message → e.message()
    // -------------------------------------------------------------------------

    @Test
    fun `exception message property maps to message(), the String? it is`() {
        val cpp = transpileSource(
            """
            fun test() {
                try {
                    throw RuntimeException("test error")
                } catch (e: Exception) {
                    val msg = e.message
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                try {
                    throw ktox::RuntimeException("test error");
                }
                catch (ktox::Exception& e) {
                    const auto msg = e.message();
                }
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 4. try-catch-finally → RAII ScopeGuard
    // -------------------------------------------------------------------------

    @Test
    fun `try-catch-finally uses RAII ScopeGuard for finally semantics`() {
        val cpp = transpileSource(
            """
            fun test() {
                var x = 0
                try {
                    x = 1
                } catch (e: Exception) {
                    x = 2
                } finally {
                    x = 3
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                auto x = 0;
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        x = 3;
                    });
                    try {
                        x = 1;
                    }
                    catch (ktox::Exception& e) {
                        x = 2;
                    }
                }
            }
            """.trimIndent(),
        )
        assertFalse(
            cpp.contains("// finally:"),
            "old comment-based finally stub must not appear",
        )
    }

    @Test
    fun `try-catch-finally with return in catch still emits ScopeGuard`() {
        val cpp = transpileSource(
            """
            fun test(): String {
                try {
                    throw RuntimeException("boom")
                } catch (e: Exception) {
                    return "caught"
                } finally {
                    val cleanup = 42
                }
                return "ok"
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            std::string test() {
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        const auto cleanup = 42;
                    });
                    try {
                        throw ktox::RuntimeException("boom");
                    }
                    catch (ktox::Exception& e) {
                        return "caught";
                    }
                }
                return "ok";
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 5. try-finally (no catch) → RAII ScopeGuard with direct body
    // -------------------------------------------------------------------------

    @Test
    fun `try-finally without catch uses RAII ScopeGuard and emits body directly`() {
        val cpp = transpileSource(
            """
            fun test() {
                var x = 0
                try {
                    x = 1
                } finally {
                    x = 2
                }
            }
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            auto test() {
                auto x = 0;
                {
                    auto __ktox_finally = ktox::ScopeGuard([&] {
                        x = 2;
                    });
                    x = 1;
                }
            }
            """.trimIndent(),
        )
        // No bare try { } without a catch – body is emitted directly.
        assertFalse(
            cpp.contains("try {"),
            "try-finally without catch must not emit a C++ try block",
        )
    }

    // -------------------------------------------------------------------------
    // 6. Nested try-catch
    // -------------------------------------------------------------------------

    @Test
    fun `nested try-catch blocks are emitted correctly`() {
        val cpp = transpileSource(
            """
            fun test(): Int {
                var result = 0
                try {
                    result += 1
                    try {
                        result += 2
                    } catch (e: Exception) {
                        result += 10
                    }
                    result += 4
                } catch (e: Exception) {
                    result += 100
                }
                return result
            }
            """.trimIndent(),
        )
        // Both outer and inner try/catch blocks should be present
        val outerCatch = cpp.indexOf("catch (ktox::Exception& e)")
        val innerCatch = cpp.indexOf("catch (ktox::Exception& e)", outerCatch + 1)
        assert(outerCatch >= 0) { "outer catch block must be present" }
        assert(innerCatch >= 0) { "inner catch block must be present" }
    }

    // -------------------------------------------------------------------------
    // 7. OO exception classes extending standard Kotlin exception types
    // -------------------------------------------------------------------------

    @Test
    fun `class extending RuntimeException extends the runtime's RuntimeException`() {
        val cpp = transpileSource(
            """
            class NetworkException(message: String) : RuntimeException(message)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class NetworkException : public ktox::RuntimeException {
            public:

                NetworkException(std::string message) : ktox::RuntimeException(message) {}

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `class extending Exception takes its message through the base constructor`() {
        val cpp = transpileSource(
            """
            class AppException(message: String) : Exception(message)
            """.trimIndent(),
        )
        // ktox::Exception carries the message std::exception had no constructor for, so the private `_what`
        // field and the `what()` override this used to need are gone: the base takes the message.
        assertContains(
            cpp,
            """
            class AppException : public ktox::Exception {
            public:

                AppException(std::string message) : ktox::Exception(message) {}

            };
            """.trimIndent(),
        )
        assertFalse(cpp.contains("_what"), "the message is the base's now, not a field:\n$cpp")
    }

    @Test
    fun `class extending IllegalArgumentException extends the runtime's IllegalArgumentException`() {
        val cpp = transpileSource(
            """
            class ValidationException(message: String) : IllegalArgumentException(message)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class ValidationException : public ktox::IllegalArgumentException {
            public:

                ValidationException(std::string message) : ktox::IllegalArgumentException(message) {}

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `custom exception class can be thrown and caught`() {
        val cpp = transpileSource(
            """
            class DomainException(message: String) : RuntimeException(message)

            fun test(): String {
                try {
                    throw DomainException("domain error")
                } catch (e: DomainException) {
                    return e.message ?: "no message"
                }
                return "ok"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "class DomainException : public ktox::RuntimeException {")
        assertContains(cpp, "throw DomainException(\"domain error\");")
        assertContains(cpp, "catch (DomainException& e)")
        assertContains(cpp, "e.message()")
    }
}
