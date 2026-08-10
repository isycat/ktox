package com.isycat.ktox.panorama

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/**
 * The isolation that lets a `@PanoramaView object` be placed by a bare reference in every document:
 * its DSL registration is its class initialiser, so the consumer's classes have to be per-document
 * while the DSL — whose statics carry those registrations back to the task — stays shared.
 *
 * Class identity per loader is the whole contract, so the halves here stand in for the real ones:
 * this test's own compiled output for the consumer's views, the Kotlin runtime for the DSL. The
 * platform loader is the parent so that neither half leaks in from the test's own classpath.
 */
class DocumentClassLoadersTest {
    private val consumerClasses: File = codeSourceOf(javaClass)
    private val sharedLibrary: File = codeSourceOf(Unit::class.java)

    private fun loaders(dslClasspath: Set<File>) =
        DocumentClassLoaders(
            dslClasspath = dslClasspath,
            consumerClasspath = setOf(consumerClasses),
            parent = ClassLoader.getPlatformClassLoader(),
        )

    @Test
    fun `each document gets its own copy of a consumer class`() {
        val loaders = loaders(dslClasspath = setOf(sharedLibrary))

        val first = loaders.forDocument().use { it.loadClass(javaClass.name) }
        val second = loaders.forDocument().use { it.loadClass(javaClass.name) }

        assertNotSame(first, second, "two documents sharing a view class share its one class init")
        assertNotSame(javaClass, first)
    }

    @Test
    fun `the shared half is never duplicated into a document loader`() {
        // The consumer half carries the shared half's classes too — the real shape, since a consumer
        // compiles against the DSL. Parent-first delegation is what keeps ONE DslContext; a second
        // copy would leave every document emitting nothing.
        val loaders = loaders(dslClasspath = setOf(sharedLibrary, consumerClasses))

        val shared = loaders.shared.loadClass(javaClass.name)
        val inDocument = loaders.forDocument().use { it.loadClass(javaClass.name) }

        assertSame(shared, inDocument)
    }

    private companion object {
        fun codeSourceOf(clazz: Class<*>): File =
            File(clazz.protectionDomain.codeSource.location.toURI())
    }
}
