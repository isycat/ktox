package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * Kotlin's stdlib exception TYPES, EXECUTED under zig c++. This backend maps each Kotlin exception onto a C++ standard
 * one (CppFileTranspiler.KOTLIN_TYPE_TO_CPP), and several distinct Kotlin types share a target: RuntimeException,
 * NullPointerException, ArithmeticException and Error all become `std::runtime_error`; IllegalArgumentException and
 * NumberFormatException both become `std::invalid_argument`; IllegalStateException and UnsupportedOperationException
 * both become `std::logic_error`. Two Kotlin types that collapse onto one C++ type are ONE catch clause, so a clause
 * catches a type it must not — output that compiles, runs, and answers the wrong branch with exit 0.
 *
 * The suite never saw it because every existing probe throws and catches the SAME type. Each expected value here is
 * what the same Kotlin answers in this JVM.
 */
@RunWith(CppProbeBatch::class)
class CppExceptionTypingTest {
    @Test
    fun `a catch clause does not take a different Kotlin type that shares its C++ mapping`() {
        val kotlin =
            try {
                throw ArithmeticException("boom")
            } catch (e: NullPointerException) {
                "npe"
            } catch (e: Exception) {
                "exception"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    throw ArithmeticException("boom")
                } catch (e: NullPointerException) {
                    "npe"
                } catch (e: Exception) {
                    "exception"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `the exception types with no C++ mapping are catchable`() {
        val kotlin =
            try {
                throw NoSuchElementException("missing")
            } catch (e: NoSuchElementException) {
                "caught"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    throw NoSuchElementException("missing")
                } catch (e: NoSuchElementException) {
                    "caught"
                }
            }
            """,
            kotlin,
        )
    }

    @Test
    fun `a supertype clause still takes a subtype, as Kotlin's hierarchy says`() {
        val kotlin =
            try {
                throw NumberFormatException("nan")
            } catch (e: IllegalArgumentException) {
                "iae"
            } catch (e: Exception) {
                "exception"
            }
        CppExecutionHarness.assertProbe(
            """
            fun probe(): String {
                return try {
                    throw NumberFormatException("nan")
                } catch (e: IllegalArgumentException) {
                    "iae"
                } catch (e: Exception) {
                    "exception"
                }
            }
            """,
            kotlin,
        )
    }
}
