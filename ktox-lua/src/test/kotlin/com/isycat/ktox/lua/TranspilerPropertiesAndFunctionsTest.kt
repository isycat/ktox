package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Tests for:
 *  2. Elvis `?:` support (correct handling of `false` values via `ktox_elvis`)
 *  4. `by lazy` delegates in Lua
 *  5. Backing fields (`field` keyword in getter/setter)
 */
class TranspilerPropertiesAndFunctionsTest {

    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-props-test").toFile()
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
    // Item 2: Elvis operator fix (ktox_elvis instead of fragile `a and a or b`)
    // -------------------------------------------------------------------------

    @Test
    fun `direct elvis operator uses ktox_elvis helper`() {
        val lua = transpileSource(
            """
            fun test(x: String?): String {
                return x ?: "default"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_elvis(x, "default")
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("x ~= nil and x or"), "must not emit fragile ternary pattern")
    }

    @Test
    fun `elvis on function call uses ktox_elvis helper`() {
        val lua = transpileSource(
            """
            fun test(): String {
                return getFoo() ?: "fallback"
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function test()
                return ktox_elvis(getFoo(), "fallback")
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 4: `by lazy` in Lua (local property)
    // -------------------------------------------------------------------------

    @Test
    fun `local by lazy property emits cached function`() {
        val lua = transpileSource(
            """
            fun test(): Int {
                val expensive by lazy { computeIt() }
                return expensive()
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function test()
                local __expensive_value = nil
                local __expensive_init = false
                local function expensive()
                    if not __expensive_init then
                        __expensive_value = computeIt()
                        __expensive_init = true
                    end
                    return __expensive_value
                end
                return expensive()
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `member by lazy property emits cached getter`() {
        val lua = transpileSource(
            """
            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Foo:new()
                local self = setmetatable({}, Foo)
                self.__expensive_lazy = nil
                self.__expensive_lazy_done = false
                return self
            end

            function Foo:getExpensive()
                if not self.__expensive_lazy_done then
                    self.__expensive_lazy = computeIt()
                    self.__expensive_lazy_done = true
                end
                return self.__expensive_lazy
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `constructor emits lazy backing field initializer`() {
        val lua = transpileSource(
            """
            class Foo {
                val expensive: Int by lazy { computeIt() }
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Foo:new()
                local self = setmetatable({}, Foo)
                self.__expensive_lazy = nil
                self.__expensive_lazy_done = false
                return self
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Item 5: Backing fields (`field` keyword)
    // -------------------------------------------------------------------------

    @Test
    fun `getter using field keyword transpiles to self dot propName`() {
        val lua = transpileSource(
            """
            class Box {
                var width: Int = 0
                    get() = field * 2
            }
            """.trimIndent(),
        )
        assertContains(
            lua,
            """
            function Box:getWidth()
                return ktox_imul(self.width, 2)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `setter using field keyword transpiles to self dot propName`() {
        val lua = transpileSource(
            """
            class Box {
                var width: Int = 0
                    set(value) { field = value / 2 }
            }
            """.trimIndent(),
        )
        // `value` is an Int and so is `width`, so Kotlin TRUNCATES here — this asserted the float
        // divide, which is the defect the type-driven gate removed.
        assertContains(
            lua,
            """
            function Box:setWidth(value)
                self.width = ktox_wrap32(ktox_idiv(value, 2))
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Get/set transpilation: custom getter/setter routing and backing fields
    // -------------------------------------------------------------------------

    @Test
    fun `expression getter body routes call site through getXxx()`() {
        val defFile = File(tempDir, "Foo.kt").apply {
            writeText(
                """
                class Foo {
                    val computed: Int get() = 42
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun test(f: Foo): Int = f.computed
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        assertContains(
            lua,
            """
            function test(f)
                return f:getComputed()
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f.computed"), "direct field access must not be emitted for property with getter")
    }

    @Test
    fun `block getter body routes call site through getXxx()`() {
        val defFile = File(tempDir, "Foo.kt").apply {
            writeText(
                """
                class Foo {
                    var counter: Int
                        get() {
                            return 0
                        }
                        set(value) {
                            println(value)
                        }
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun test(f: Foo): Int = f.counter
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        assertContains(
            lua,
            """
            function test(f)
                return f:getCounter()
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f.counter"), "direct field access must not be emitted for property with getter")
    }

    @Test
    fun `block setter body routes assignment through setXxx()`() {
        val defFile = File(tempDir, "Foo.kt").apply {
            writeText(
                """
                class Foo {
                    var counter: Int
                        get() {
                            return 0
                        }
                        set(value) {
                            println(value)
                        }
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun test(f: Foo) {
                    f.counter = 5
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        assertContains(
            lua,
            """
            function test(f)
                f:setCounter(5)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f.counter = "), "direct assignment must not be emitted for property with setter")
    }

    @Test
    fun `property without custom getter remains direct field access`() {
        val defFile = File(tempDir, "Foo.kt").apply {
            writeText(
                """
                class Foo {
                    var plainProp: String = "hello"
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun test(f: Foo): String = f.plainProp
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        assertContains(
            lua,
            """
            function test(f)
                return f.plainProp
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f:getPlainProp()"), "no getter function should be called on a plain property")
    }

    @Test
    fun `property without custom setter remains direct assignment`() {
        val defFile = File(tempDir, "Foo.kt").apply {
            writeText(
                """
                class Foo {
                    var plainProp: String = "hello"
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                fun test(f: Foo) {
                    f.plainProp = "world"
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        assertContains(
            lua,
            """
            function test(f)
                f.plainProp = "world"
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f:setPlainProp("), "no setter function should be called on a plain property")
    }

    @Test
    fun `NativeName property with initializer still gets backing field in constructor`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            class Entity {
                @get:NativeName("GetName")
                @set:NativeName("SetName")
                var name: String = "Entity"
            }
            """.trimIndent(),
        )
        // The backing field must be initialised and native getter/setter emitted.
        assertContains(
            lua,
            """
            function Entity:new()
                local self = setmetatable({}, Entity)
                self.name = "Entity"
                return self
            end

            function Entity:GetName()
                return self.name
            end

            function Entity:SetName(value)
                self.name = value
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `unbacked property (custom getter and setter) has no backing field in constructor`() {
        val lua = transpileSource(
            """
            class Foo {
                var y: Int
                    get() {
                        return 0
                    }
                    set(value) {
                        println(value)
                    }
            }
            """.trimIndent(),
        )
        // No backing field initialisation — y is unbacked.
        assertFalse(lua.contains("self.y"), "unbacked property must not appear in constructor")
        // Getter and setter must be emitted.
        assertContains(
            lua,
            """
            function Foo:getY()
                return 0
            end

            function Foo:setY(value)
                println(value)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `classpath class with custom getter and setter routes through accessor methods`() {
        // game.CustomAccessorClass is a compiled class on the test classpath (not a source file).
        // The PSI-based getter/setter detection only applies when the class is passed as allSourceFiles.
        // When the definition is available in allSourceFiles, accessor routing should work.
        val defFile = File(tempDir, "CustomAccessorClass.kt").apply {
            writeText(
                """
                package game
                class CustomAccessorClass {
                    val computedVal: Int get() = 42
                    var counter: Int
                        get() { return 0 }
                        set(value) { println(value) }
                    var plainProp: String = "hello"
                }
                """.trimIndent(),
            )
        }
        val callFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CustomAccessorClass
                fun test(obj: CustomAccessorClass): Int {
                    val v = obj.computedVal
                    val c = obj.counter
                    obj.counter = 5
                    val p = obj.plainProp
                    obj.plainProp = "world"
                    return v + c
                }
                """.trimIndent(),
            )
        }
        val lua = transpiler.transpile(callFile, allSourceFiles = listOf(defFile, callFile))
        // Properties with custom getter/setter → function calls; plain property → direct field access
        assertContains(
            lua,
            """
            function test(obj)
                local v = obj:getComputedVal()
                local c = obj:getCounter()
                obj:setCounter(5)
                local p = obj.plainProp
                obj.plainProp = "world"
                return ktox_wrap32(v + c)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("obj:getPlainProp()"))
        assertFalse(lua.contains("obj.computedVal"), "direct field access must not be emitted for getter property")
        assertFalse(lua.contains("obj.counter"), "direct field access must not be emitted for getter/setter property")
    }
}
