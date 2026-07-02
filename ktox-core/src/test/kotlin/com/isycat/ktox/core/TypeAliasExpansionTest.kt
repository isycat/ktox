package com.isycat.ktox.core

import org.junit.After
import org.junit.Test
import java.net.URLClassLoader
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Verifies [expandTypeAlias] reads a Kotlin typealias's underlying class from classpath `@Metadata`.
 * kotlin-stdlib declares `typealias ArrayList<E> = java.util.ArrayList<E>` (and siblings) in the
 * `kotlin.collections` package, giving a stable, always-present classpath typealias to test against.
 */
class TypeAliasExpansionTest {
    @After
    fun tearDown() {
        transpilerClassLoader.remove()
    }

    @Test
    fun `expands a classpath typealias to its underlying class`() {
        val stdlibUrl = Unit::class.java.protectionDomain.codeSource.location
        val loader = URLClassLoader(arrayOf(stdlibUrl), Unit::class.java.classLoader)
        transpilerClassLoader.set(loader)

        assertEquals("java.util.ArrayList", expandTypeAlias("kotlin.collections.ArrayList"))
        assertEquals("java.util.HashMap", expandTypeAlias("kotlin.collections.HashMap"))
        // A real class is not a typealias.
        assertNull(expandTypeAlias("kotlin.collections.AbstractList"))
        // forNameOrPropertyType resolves a typealias to its real JVM class.
        assertEquals(java.util.ArrayList::class.java, forNameOrPropertyType("kotlin.collections.ArrayList"))
    }
}
