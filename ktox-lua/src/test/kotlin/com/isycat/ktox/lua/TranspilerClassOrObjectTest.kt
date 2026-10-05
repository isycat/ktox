package com.isycat.ktox.lua

import com.isycat.ktox.lua.KotlinToLuaTranspiler
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for [com.isycat.ktox.core.KtClassOrObjectTranspiler] support, the legacy
 * [com.isycat.ktox.core.KtClassTranspiler] override path, and best-match selection when
 * multiple [com.isycat.ktox.core.KtTranspilerOverride] entries are present on a single
 * annotation.
 *
 * Sections:
 * 1. Baseline: unoverridden classes and objects produce standard Lua output.
 * 2. Old [com.isycat.ktox.core.KtClassTranspiler] override — both PSI (source-level) and
 *    classpath (cross-jar) resolution paths.
 * 3. New [com.isycat.ktox.core.KtClassOrObjectTranspiler] override — both paths.
 * 4. [com.isycat.ktox.core.KtObjectTranspiler] override via PSI.
 * 5. Multi-override best-match: exact-kind transpiler wins over shared transpiler.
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

    // ─── 1. Baseline: standard Lua output without any transpiler override ─────

    @Test
    fun `normal class without override emits standard Lua table and constructor`() {
        val lua = transpileSource(
            """
            class Widget(val label: String) {
                fun show() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            ---@class Widget
            ---@field label string
            Widget = {}
            Widget.__index = Widget

            function Widget:new(label)
                local self = setmetatable({}, Widget)
                self.label = label
                return self
            end

            function Widget:show()
            end
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `normal object without override emits standard Lua singleton table`() {
        val lua = transpileSource(
            """
            object Config {
                val maxRetries = 3
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            Config = {}
            function Config:toString() return "Config" end
            setmetatable(Config, { __tostring = function(a) return a:toString() end })

            Config.maxRetries = 3

            function Config.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("local Config"), "object singleton must not be declared local")
    }

    @Test
    fun `implicit this inside object qualifies members with the object name not self`() {
        val lua = transpileSource(
            """
            object Counter {
                var n = 0
                fun bump() { n += 1; log() }
                fun log() {}
            }
            """.trimIndent(),
        )
        // Object methods are emitted as `Counter.bump()` (dot, no `self` parameter), so the
        // implicit receiver must be the object's table, not `self` (which would be nil), and
        // an internal method call must be qualified rather than emitted as a bare global.
        assertContains(lua, "Counter.n = ktox_wrap32(Counter.n + 1)")
        assertContains(lua, "Counter.log()")
        assertFalse(lua.contains("self.n"), "object member read must not use the nil `self`")
        assertFalse(
            Regex("""(^|[^.\w])log\(\)""").containsMatchIn(lua.substringAfter("function Counter.bump()")),
            "internal object method call must be qualified, not a bare global",
        )
    }

    @Test
    fun `object member referenced via string-template interpolation is qualified with the object`() {
        val lua = transpileSource(
            """
            object Cfg {
                const val NAME = "x"
                fun greet(): String = "hi ${'$'}NAME!"
            }
            """.trimIndent(),
        )
        // `$NAME` inside the object must resolve to Cfg.NAME, not the nil global NAME — and NAME is a
        // (non-null) String, so it needs no tostring (Lua `..` concatenates strings directly).
        assertContains(lua, "Cfg.NAME")
        assertFalse(lua.contains("tostring(Cfg.NAME)"), "a non-null String const needs no tostring, got:\n$lua")
    }

    // ─── 2. Old KtClassTranspiler override (PSI + classpath) ─────────────────

    @Test
    fun `KtClassTranspiler override via source annotation routes class through class-specific transpiler`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOnlyTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClass>(
                transpilerClass = TestClassOnlyTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiClassOnlyAnnotation

            @PsiClassOnlyAnnotation
            class Component {
                fun ping(): String = "pong"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOnly:Component
            ---@return string
            function Component:ping()
                return "pong"
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("Component = {}"), "standard class table must not be emitted")
    }

    @Test
    fun `KtClassTranspiler override via classpath annotation routes source class through class-specific transpiler`() {
        val lua = transpileSource(
            """
            import lua.ClassOnlyAnnotation

            @ClassOnlyAnnotation
            class Component {
                fun ping(): String = "pong"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOnly:Component
            ---@return string
            function Component:ping()
                return "pong"
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("Component = {}"), "standard class table must not be emitted")
    }

    @Test
    fun `a class transpiler takes the call sites of a function of its class's name`() {
        // ktox-dota-lib's `ktFunction` is a class and a top-level function of its name, and the class's transpiler lowers
        // every call of either. The frontend binds `callSite(3)` to the function: rendered as that function's call, the
        // lowering never ran, and ktox-dota's KV references shipped as plain calls.
        val lua =
            transpileSource(
                """
                import lua.callSite

                fun probe() = listOf(callSite(3), callSite("y"))
                """.trimIndent(),
            )
        assertContains(lua, "callSite:new(\"lowered 1\"), callSite:new(\"lowered 1\")")
    }

    // ─── 3. New KtClassOrObjectTranspiler override (PSI + classpath) ─────────

    @Test
    fun `KtClassOrObjectTranspiler override via source annotation applied to class`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiClassOrObjectAnnotation

            @PsiClassOrObjectAnnotation
            class EventSource {
                fun emit(name: String) {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:EventSource
            ---@param name string
            function EventSource:emit(name)
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("EventSource = {}"), "standard class table must not be emitted")
    }

    @Test
    fun `KtClassOrObjectTranspiler override via source annotation applied to object`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiClassOrObjectAnnotation

            @PsiClassOrObjectAnnotation
            object EventRegistry {
                val version = 1
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:EventRegistry
            EventRegistry.version = 1

            function EventRegistry.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("EventRegistry = {}"), "standard object table must not be emitted")
    }

    @Test
    fun `KtClassOrObjectTranspiler override via classpath annotation applied to source class`() {
        val lua = transpileSource(
            """
            import lua.ClassOrObjectAnnotation

            @ClassOrObjectAnnotation
            class ManagedClass {
                fun describe(): String = "managed"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:ManagedClass
            ---@return string
            function ManagedClass:describe()
                return "managed"
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("ManagedClass = {}"), "standard class table must not be emitted")
    }

    @Test
    fun `KtClassOrObjectTranspiler override via classpath annotation applied to source object`() {
        val lua = transpileSource(
            """
            import lua.ClassOrObjectAnnotation

            @ClassOrObjectAnnotation
            object ManagedSingleton {
                val version = 1
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:ManagedSingleton
            ManagedSingleton.version = 1

            function ManagedSingleton.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("ManagedSingleton = {}"), "standard object table must not be emitted")
    }

    // ─── 4. KtObjectTranspiler override via PSI ───────────────────────────────

    @Test
    fun `KtObjectTranspiler override via source annotation applied to object`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtObjectDeclaration>(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiObjectAnnotation

            @PsiObjectAnnotation
            object SpecialSingleton {
                val tag = "special"
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- objectOverride:SpecialSingleton
            SpecialSingleton.tag = "special"

            function SpecialSingleton.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("SpecialSingleton = {}"), "standard object table must not be emitted")
    }

    // ─── 5. Multi-override best-match: exact-kind transpiler wins ─────────────

    @Test
    fun `KtClassTranspiler wins over KtClassOrObjectTranspiler for class in multi-override via source annotation`() {
        // KtClassTranspiler (score 3) outranks KtClassOrObjectTranspiler (score 2) for KtClass.
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOnlyTranspiler
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClass>(
                transpilerClass = TestClassOnlyTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiKindAnnotation

            @PsiMultiKindAnnotation
            class Widget {
                fun ping(): String = "pong"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOnly:Widget
            ---@return string
            function Widget:ping()
                return "pong"
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOrObject:Widget"), "KtClassOrObjectTranspiler must not win for class")
    }

    @Test
    fun `KtClassOrObjectTranspiler used for object when only KtClassTranspiler and KtClassOrObjectTranspiler are present`() {
        // KtClassTranspiler (score 3) does not apply to objects; KtClassOrObjectTranspiler
        // (score 2) is the best available match.
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOnlyTranspiler
            import lua.TestClassOrObjectTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClass>(
                transpilerClass = TestClassOnlyTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiKindAnnotation

            @PsiMultiKindAnnotation
            object Registry {
                val version = 1
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:Registry
            Registry.version = 1

            function Registry.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOnly:Registry"), "KtClassTranspiler must not apply to objects")
    }

    @Test
    fun `KtObjectTranspiler wins over KtClassOrObjectTranspiler for object in multi-override via source annotation`() {
        // KtObjectTranspiler (score 3) outranks KtClassOrObjectTranspiler (score 2) for
        // KtObjectDeclaration.
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtObjectDeclaration>(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiOverrideAnnotation

            @PsiMultiOverrideAnnotation
            object DataRegistry {
                val tag = "registry"
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- objectOverride:DataRegistry
            DataRegistry.tag = "registry"

            function DataRegistry.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOrObject:DataRegistry"), "KtClassOrObjectTranspiler must not win for object")
    }

    @Test
    fun `KtClassOrObjectTranspiler used for class when no class-specific override exists in multi-override via source annotation`() {
        // KtObjectTranspiler does not apply to classes; KtClassOrObjectTranspiler (score 2)
        // is the best match.
        val lua = transpileSource(
            """
            import com.isycat.ktox.core.KtTranspilerOverride
            import lua.TestClassOrObjectTranspiler
            import lua.TestObjectOverrideTranspiler

            @Target(AnnotationTarget.CLASS)
            @Retention(AnnotationRetention.RUNTIME)
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtClassOrObject>(
                transpilerClass = TestClassOrObjectTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            @KtTranspilerOverride<org.jetbrains.kotlin.psi.KtObjectDeclaration>(
                transpilerClass = TestObjectOverrideTranspiler::class,
                target = AnnotationTarget.CLASS,
            )
            annotation class PsiMultiOverrideAnnotation

            @PsiMultiOverrideAnnotation
            class DataHolder {
                fun getValue(): Int = 42
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:DataHolder
            ---@return number
            function DataHolder:getValue()
                return 42
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- objectOverride:DataHolder"), "KtObjectTranspiler must not apply to classes")
    }

    // ─── Multi-override best-match via classpath annotation (cross-jar) ───────

    @Test
    fun `KtClassTranspiler wins over KtClassOrObjectTranspiler for class in multi-override via classpath annotation`() {
        val lua = transpileSource(
            """
            import lua.ClassAndClassOrObjectAnnotation

            @ClassAndClassOrObjectAnnotation
            class AnnotatedSource {
                fun ping(): String = "pong"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOnly:AnnotatedSource
            ---@return string
            function AnnotatedSource:ping()
                return "pong"
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOrObject:AnnotatedSource"), "KtClassOrObjectTranspiler must not win for class")
    }

    @Test
    fun `KtClassOrObjectTranspiler used for object when KtClassTranspiler is the only other override via classpath annotation`() {
        val lua = transpileSource(
            """
            import lua.ClassAndClassOrObjectAnnotation

            @ClassAndClassOrObjectAnnotation
            object AnnotatedSingleton {
                val version = 1
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:AnnotatedSingleton
            AnnotatedSingleton.version = 1

            function AnnotatedSingleton.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOnly:AnnotatedSingleton"), "KtClassTranspiler must not apply to objects")
    }

    @Test
    fun `KtObjectTranspiler wins over KtClassOrObjectTranspiler for object in multi-override via classpath annotation`() {
        val lua = transpileSource(
            """
            import lua.MultiOverrideAnnotation

            @MultiOverrideAnnotation
            object AnnotatedSingleton {
                val tag = "registry"
                fun reset() {}
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- objectOverride:AnnotatedSingleton
            AnnotatedSingleton.tag = "registry"

            function AnnotatedSingleton.reset()
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- classOrObject:AnnotatedSingleton"), "KtClassOrObjectTranspiler must not win for object")
    }

    @Test
    fun `KtClassOrObjectTranspiler used for class when no class-specific override exists in multi-override via classpath annotation`() {
        val lua = transpileSource(
            """
            import lua.MultiOverrideAnnotation

            @MultiOverrideAnnotation
            class AnnotatedSource {
                fun getValue(): Int = 42
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            -- classOrObject:AnnotatedSource
            ---@return number
            function AnnotatedSource:getValue()
                return 42
            end
            """.trimIndent().trim(),
        )
        assertFalse(lua.contains("-- objectOverride:AnnotatedSource"), "KtObjectTranspiler must not apply to classes")
    }

    // ─── 6. Re-entry guard: transpileDefault(cls) on same element must not loop ─

    @Test
    fun `transpiler override that calls transpileDefault on its own class terminates and emits default output`() {
        val lua = transpileSource(
            """
            import lua.SelfDelegatingAnnotation

            @SelfDelegatingAnnotation
            class Widget(val label: String) {
                fun show() {}
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("-- selfDelegating:Widget"), "marker from override must appear")
        assertTrue(lua.contains("Widget = {}"), "default class table must be emitted via re-entry fallback")
        assertTrue(lua.contains("function Widget:show()"), "class member must be emitted")
    }

    @Test
    fun `transpiler override calling transpileDefault on its class still terminates when co-located with another declaration`() {
        val lua = transpileSource(
            """
            import lua.SelfDelegatingAnnotation

            object Helper {
                fun noop(): Int = 0
            }

            @SelfDelegatingAnnotation
            class Widget(val label: String) {
                fun show() {}
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("-- selfDelegating:Widget"), "marker from override must appear")
        assertTrue(lua.contains("Widget = {}"), "default class table must be emitted via re-entry fallback")
        assertTrue(lua.contains("function Widget:show()"), "class member must be emitted")
        assertTrue(lua.contains("function Helper.noop()"), "co-located object must also be emitted")
    }

    @Test
    fun `KtClassTranspiler override without self-delegation co-located with object transpiles both correctly`() {
        val lua = transpileSource(
            """
            import lua.ClassOnlyAnnotation

            object Helper {
                fun noop(): Int = 0
            }

            @ClassOnlyAnnotation
            class Component {
                fun ping(): String = "pong"
            }
            """.trimIndent(),
        )
        assertTrue(lua.contains("-- classOnly:Component"), "class override marker must appear")
        assertTrue(lua.contains("function Helper.noop()"), "co-located object must be transpiled")
        assertTrue(lua.contains("function Component:ping()"), "class member must be emitted")
        assertFalse(lua.contains("Component = {}"), "standard class table must not be emitted by override")
    }
}
