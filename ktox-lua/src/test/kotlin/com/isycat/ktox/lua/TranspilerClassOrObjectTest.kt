package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for [com.isycat.ktox.core.KtClassOrObjectTranspiler] support and multiple
 * [com.isycat.ktox.core.KtTranspilerOverride] best-match selection.
 */
class TranspilerClassOrObjectTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-classobj-test").toFile()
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

    // ─── KtClassOrObjectTranspiler via single @KtTranspilerOverride ─────────────────────

    @Test
    fun `KtClassOrObjectTranspiler override applied to annotated class`() {
        // Source-level annotation pointing to TestClassOrObjectTranspiler via PSI
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiClassOrObjectAnnotation

            @PsiClassOrObjectAnnotation
            class MyClass(val x: Int)
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:MyClass")
        assertFalse(lua.contains("MyClass = {}"), message = "Standard Lua class table should not be emitted")
    }

    @Test
    fun `KtClassOrObjectTranspiler override applied to annotated object`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiClassOrObjectAnnotation

            @PsiClassOrObjectAnnotation
            object MyObject {
                val version = 1
            }
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:MyObject")
        assertFalse(lua.contains("MyObject = {}"), message = "Standard Lua object table should not be emitted")
    }

    // ─── KtClassOrObjectTranspiler via classpath (cross-jar) reflection ──────────────────

    @Test
    fun `KtClassOrObjectTranspiler override from classpath annotation applies to annotated source class`() {
        // @ClassOrObjectAnnotation is compiled (on the test classpath), carrying
        // @KtTranspilerOverride(transpilerClass = TestClassOrObjectTranspiler::class).
        // When a source class is annotated with it, the override is resolved via classpath
        // reflection — matching real cross-jar usage where the annotation lives in a dependency.
        val lua = transpileSource(
            """
            import lua.ClassOrObjectAnnotation

            @ClassOrObjectAnnotation
            class ManagedClass(val id: Int)
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:ManagedClass")
        assertFalse(lua.contains("ManagedClass = {}"), message = "Standard Lua class table should not be emitted")
    }

    @Test
    fun `KtClassOrObjectTranspiler override from classpath annotation applies to annotated source object`() {
        val lua = transpileSource(
            """
            import lua.ClassOrObjectAnnotation

            @ClassOrObjectAnnotation
            object ManagedSingleton {
                val version = 1
            }
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:ManagedSingleton")
        assertFalse(lua.contains("ManagedSingleton = {}"), message = "Standard Lua object table should not be emitted")
    }

    // ─── Object annotation override (KtObjectTranspiler-level) ──────────────────────────

    @Test
    fun `KtObjectTranspiler override applied to annotated object via source annotation`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiObjectAnnotation

            @PsiObjectAnnotation
            object SpecialSingleton {
                val tag = "special"
            }
            """.trimIndent(),
        )
        assertContains(lua, "-- objectOverride:SpecialSingleton")
        assertFalse(lua.contains("SpecialSingleton = {}"), message = "Standard Lua object table should not be emitted")
    }

    // ─── Multiple @KtTranspilerOverride best-match selection ─────────────────────────────

    @Test
    fun `multiple KtTranspilerOverride - KtClassOrObjectTranspiler used for class when no class-specific override exists`() {
        // Annotation has KtClassOrObjectTranspiler (score 2) + KtObjectTranspiler (score 3 for objects).
        // For a KtClass: KtClassOrObjectTranspiler wins (score 2 > score 1 for object-specific).
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiOverrideAnnotation

            @PsiMultiOverrideAnnotation
            class DataHolder(val value: Int)
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:DataHolder",
            message = "KtClassOrObjectTranspiler should win for KtClass when no KtClassTranspiler override is present")
        assertFalse(lua.contains("-- objectOverride:DataHolder"))
    }

    @Test
    fun `multiple KtTranspilerOverride - KtObjectTranspiler wins for object over KtClassOrObjectTranspiler`() {
        // Same annotation as above. For a KtObjectDeclaration: KtObjectTranspiler wins (score 3).
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiOverrideAnnotation

            @PsiMultiOverrideAnnotation
            object DataRegistry {
                val tag = "registry"
            }
            """.trimIndent(),
        )
        assertContains(lua, "-- objectOverride:DataRegistry",
            message = "KtObjectTranspiler should win for KtObjectDeclaration (score 3 > score 2)")
        assertFalse(lua.contains("-- classOrObject:DataRegistry"))
    }

    // ─── Multiple @KtTranspilerOverride via classpath (cross-jar) ────────────────────────

    @Test
    fun `multiple KtTranspilerOverride from classpath annotation - KtClassOrObjectTranspiler used for source class`() {
        // @MultiOverrideAnnotation is compiled and carries both TestClassOrObjectTranspiler and
        // TestObjectOverrideTranspiler overrides. For a source class, TestClassOrObjectTranspiler
        // wins (score 2 over score 1 for the object-specific override).
        val lua = transpileSource(
            """
            import lua.MultiOverrideAnnotation

            @MultiOverrideAnnotation
            class AnnotatedSource(val id: Int)
            """.trimIndent(),
        )
        assertContains(lua, "-- classOrObject:AnnotatedSource",
            message = "KtClassOrObjectTranspiler should win for KtClass (score 2 > score 1)")
        assertFalse(lua.contains("-- objectOverride:AnnotatedSource"))
    }

    @Test
    fun `multiple KtTranspilerOverride from classpath annotation - KtObjectTranspiler wins for source object`() {
        // Same annotation applied to a source object: TestObjectOverrideTranspiler wins (score 3).
        val lua = transpileSource(
            """
            import lua.MultiOverrideAnnotation

            @MultiOverrideAnnotation
            object AnnotatedSingleton {
                val tag = "registry"
            }
            """.trimIndent(),
        )
        assertContains(lua, "-- objectOverride:AnnotatedSingleton",
            message = "KtObjectTranspiler should win for KtObjectDeclaration (score 3 > score 2)")
        assertFalse(lua.contains("-- classOrObject:AnnotatedSingleton"))
    }
}
