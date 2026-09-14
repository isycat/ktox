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
 *   - `e.message` → `e.what()`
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
    fun `throw RuntimeException maps to throw std-runtime-error`() {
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
                throw std::runtime_error(msg);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IllegalArgumentException maps to throw std-invalid-argument`() {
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
                throw std::invalid_argument(msg);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IllegalStateException maps to throw std-logic-error`() {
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
                throw std::logic_error("bad state");
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `throw IndexOutOfBoundsException maps to throw std-out-of-range`() {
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
                throw std::out_of_range("out of range");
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
                    throw std::runtime_error("error");
                }
                catch (std::runtime_error& e) {
                    return "caught";
                }
                return "no exception";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `catch Exception maps to catch std-exception`() {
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
                    throw std::runtime_error("error");
                }
                catch (std::exception& e) {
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
                    throw std::invalid_argument("bad arg");
                }
                catch (std::invalid_argument& e) {
                    return "illegal";
                }
                catch (std::exception& e) {
                    return "other";
                }
                return "none";
            }
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // 3. e.message → e.what()
    // -------------------------------------------------------------------------

    @Test
    fun `exception message property maps to what() call`() {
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
                    throw std::runtime_error("test error");
                }
                catch (std::exception& e) {
                    const auto msg = e.what();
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
                    catch (std::exception& e) {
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
                        throw std::runtime_error("boom");
                    }
                    catch (std::exception& e) {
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
        val outerCatch = cpp.indexOf("catch (std::exception& e)")
        val innerCatch = cpp.indexOf("catch (std::exception& e)", outerCatch + 1)
        assert(outerCatch >= 0) { "outer catch block must be present" }
        assert(innerCatch >= 0) { "inner catch block must be present" }
    }

    // -------------------------------------------------------------------------
    // 7. OO exception classes extending standard Kotlin exception types
    // -------------------------------------------------------------------------

    @Test
    fun `class extending RuntimeException generates valid C++ class extending std-runtime-error`() {
        val cpp = transpileSource(
            """
            class NetworkException(message: String) : RuntimeException(message)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class NetworkException : public std::runtime_error {
            public:

                NetworkException(std::string message) : std::runtime_error(message) {}

            };
            """.trimIndent(),
        )
    }

    @Test
    fun `class extending Exception generates C++ class with what() override`() {
        val cpp = transpileSource(
            """
            class AppException(message: String) : Exception(message)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class AppException : public std::exception {
                std::string _what;
            public:

                AppException(std::string message) : _what(message) {}

                const char* what() const noexcept override { return _what.c_str(); }
            };
            """.trimIndent(),
        )
    }

    @Test
    fun `class extending IllegalArgumentException generates valid C++ class extending std-invalid-argument`() {
        val cpp = transpileSource(
            """
            class ValidationException(message: String) : IllegalArgumentException(message)
            """.trimIndent(),
        )
        assertContains(
            cpp,
            """
            class ValidationException : public std::invalid_argument {
            public:

                ValidationException(std::string message) : std::invalid_argument(message) {}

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
                    return e.message
                }
                return "ok"
            }
            """.trimIndent(),
        )
        assertContains(cpp, "class DomainException : public std::runtime_error {")
        assertContains(cpp, "throw DomainException(\"domain error\");")
        assertContains(cpp, "catch (DomainException& e)")
        assertContains(cpp, "e.what()")
    }
}
