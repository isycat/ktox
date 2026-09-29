package com.isycat.ktox.lua

import com.isycat.ktox.lua.transpiler.LuaVersion
import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerInfixAndExtensionTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-test").toFile()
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

    /** Transpile under a Lua 5.3 target (native bitwise operators) instead of the 5.1 default. */
    private fun transpileSource53(source: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        val t53 = KotlinToLuaTranspiler(luaVersion = LuaVersion.LUA_5_3)
        try {
            return t53.transpile(file, allSourceFiles = listOf(file))
        } finally {
            t53.close()
        }
    }

    // -------------------------------------------------------------------------
    // Infix bitwise operators
    // -------------------------------------------------------------------------

    @Test
    fun `infix xor maps to bit_bxor for numbers under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, b: Int): Int = a xor b
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, b)
                return bit.bxor(a, b)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a ~ b"), "Lua 5.1 must not emit the 5.3 ~ operator")
    }

    @Test
    fun `infix and maps to bit_band for numbers under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, b: Int): Int = a and b
                """.trimIndent(),
            )
        val expected =
            """
            function test(a, b)
                return bit.band(a, b)
            end
            """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `infix or maps to bit_bor for numbers under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, b: Int): Int = a or b
                """.trimIndent(),
            )
        val expected =
            """
            function test(a, b)
                return bit.bor(a, b)
            end
            """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `bitwise operators emit native 5_3 operators under Lua 5_3 target`() {
        val lua =
            transpileSource53(
                """
                fun band(a: Int, b: Int): Int = a and b
                fun bor(a: Int, b: Int): Int = a or b
                fun bxor(a: Int, b: Int): Int = a xor b
                fun lsh(a: Int, n: Int): Int = a shl n
                """.trimIndent(),
            )
        assertContains(lua, "a & b")
        assertContains(lua, "a | b")
        assertContains(lua, "a ~ b")
        assertContains(lua, "a << n")
        assertFalse(lua.contains("bit."), "Lua 5.3 must use operators, not the bit library:\n$lua")
    }

    @Test
    fun `infix and maps to Lua bitwise AND for booleans`() {
        val lua =
            transpileSource(
                """
                fun test(a: Boolean, b: Boolean): Boolean = a and b
                """.trimIndent(),
            )
        val expected =
            """
            function test(a, b)
                return a and b
            end
            """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `infix or maps to Lua or for booleans`() {
        val lua =
            transpileSource(
                """
                fun test(a: Boolean, b: Boolean): Boolean = a or b
                """.trimIndent(),
            )
        val expected =
            """
            function test(a, b)
                return a or b
            end
            """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `infix shl maps to bit_lshift under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, n: Int): Int = a shl n
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, n)
                return bit.lshift(a, n)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a << n"), "Lua 5.1 must not emit the 5.3 << operator")
    }

    @Test
    fun `infix shr maps to bit_arshift under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, n: Int): Int = a shr n
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, n)
                return bit.arshift(a, n)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a >> n"), "Lua 5.1 must not emit the 5.3 >> operator")
    }

    @Test
    fun `infix ushr maps to bit_rshift under Lua 5_1 default`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, n: Int): Int = a ushr n
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, n)
                return bit.rshift(a, n)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Infix zip
    // -------------------------------------------------------------------------

    @Test
    fun `infix zip maps to ktox_zip`() {
        val lua =
            transpileSource(
                """
                fun test(a: List<Int>, b: List<Int>) = a zip b
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, b)
                return ktox_zip(a, b)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a zip b"), "infix zip must not appear verbatim")
    }

    // -------------------------------------------------------------------------
    // Infix / method matches
    // -------------------------------------------------------------------------

    @Test
    fun `infix matches emits ktox_matches`() {
        val lua =
            transpileSource(
                """
                fun test(s: String, pattern: String): Boolean = s matches pattern
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(s, pattern)
                return ktox_matches(s, pattern)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s matches"), "infix matches must not appear verbatim")
    }

    @Test
    fun `dot matches emits ktox_matches`() {
        val lua =
            transpileSource(
                """
                fun test(s: String): Boolean = s.matches("hello".toRegex())
                """.trimIndent(),
            )
        // `toRegex()` builds the runtime's Regex (ktox_Regex, a backtracking engine of ktox-lib's own - lua's
        // patterns are not regex), and the string test goes through it. It used to emit `"hello":toRegex()` — a
        // colon call on a string LITERAL, a chunk that does not LOAD (KTOX-ISSUES #235).
        assertContains(
            lua,
            """
            function test(s)
                return ktox_matches(s, ktox_Regex("hello"))
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s:matches"), "s:matches must not appear in Lua output")
    }

    @Test
    fun `file using infix matches emits ktox-lib require`() {
        val lua =
            transpileSource(
                """
                fun test(s: String, p: String) = s matches p
                """.trimIndent(),
            )
        assertContains(lua, """require("ktox-lib")""")
    }

    @Test
    fun `file using dot matches emits ktox-lib require`() {
        val lua =
            transpileSource(
                """
                fun test(s: String) = s.matches(".*")
                """.trimIndent(),
            )
        assertContains(lua, """require("ktox-lib")""")
    }

    // -------------------------------------------------------------------------
    // Custom infix functions
    // -------------------------------------------------------------------------

    @Test
    fun `custom infix function emits funcName(left, right)`() {
        val lua =
            transpileSource(
                """
                infix fun Int.myOp(other: Int): Int = this + other
                fun test(a: Int, b: Int): Int = a myOp b
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, b)
                return int_myOp(a, b)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a myOp b"), "custom infix must not appear verbatim")
    }

    // -------------------------------------------------------------------------
    // "to" as a method call
    // -------------------------------------------------------------------------

    @Test
    fun `to as method call builds the runtime's Pair`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, b: Int) = a.to(b)
                """.trimIndent(),
            )
        // The named form is the infix one written out, `(a to b)`, which keeps its parentheses.
        assertContains(
            lua,
            """
            function test(a, b)
                return (ktox_pairOf(a, b))
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a:to("), "a:to(b) must not appear in Lua output")
    }

    @Test
    fun `to as infix call emits Lua pair table`() {
        val lua =
            transpileSource(
                """
                fun test(a: Int, b: Int) = a to b
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(a, b)
                return ktox_pairOf(a, b)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("a:to("), "a:to(b) must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // with(x) { ... } scope function
    // -------------------------------------------------------------------------

    @Test
    fun `with emits Lua anonymous function call`() {
        val lua =
            transpileSource(
                """
                fun test(x: Any) {
                    with(x) {
                        println("hello")
                    }
                }
                """.trimIndent(),
            )
        // The statement IIFE wraps in `do … end` — bare, the `(` juxtaposes onto a preceding
        // expression statement and parses as a call of ITS value; a leading `;` is a lua 5.1
        // parse error at block starts (KTOX-ISSUES #279).
        assertContains(
            lua,
            """
            function test(x)
                do (function(self)
                    return println("hello")
                end)(x) end
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("with("), "with(...) must not appear in Lua output")
    }

    @Test
    fun `with returns value of last expression`() {
        val lua =
            transpileSource(
                """
                fun test(x: Int): Int = with(x) { this + 1 }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(x)
                return (function(self)
                    return ktox_wrap32(self + 1)
                end)(x)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Extension functions
    // -------------------------------------------------------------------------

    @Test
    fun `extension function definition includes self parameter`() {
        val lua =
            transpileSource(
                """
                fun String.myExtension(): String = this + "!"
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function string_myExtension(self)
                return self .. "!"
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("function myExtension()"), "extension function must have self param")
    }

    @Test
    fun `extension function with extra params includes self and params`() {
        val lua =
            transpileSource(
                """
                fun String.repeat(n: Int): String = this + n.toString()
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function string_repeat(self, n)
                return self .. ktox_tostring(n)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `call to same-file extension function uses funcName(receiver, args)`() {
        val lua =
            transpileSource(
                """
                fun String.myExt(): String = this + "!"
                fun test(s: String): String = s.myExt()
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(s)
                return string_myExt(s)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s:myExt("), "extension function call must not use colon syntax")
    }

    @Test
    fun `call to extension function with args uses funcName(receiver, args)`() {
        val lua =
            transpileSource(
                """
                fun String.prefix(p: String): String = p + this
                fun test(s: String): String = s.prefix("hello")
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(s)
                return string_prefix(s, "hello")
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s:prefix("), "extension function call must not use colon syntax")
    }

    // -------------------------------------------------------------------------
    // Operator overloads — Lua metamethods
    // -------------------------------------------------------------------------

    @Test
    fun `operator plus emits __add metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__add = function(a, b) return a:plus(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator minus emits __sub metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun minus(other: Vec2): Vec2 = Vec2(x - other.x, y - other.y)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__sub = function(a, b) return a:minus(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator times emits __mul metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun times(scalar: Int): Vec2 = Vec2(x * scalar, y * scalar)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__mul = function(a, b) return a:times(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator div emits __div metamethod via map`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun div(scalar: Int): Vec2 = Vec2(x / scalar, y / scalar)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__div = function(a, b) return a:div(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator rem emits __mod metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun rem(other: Vec2): Vec2 = Vec2(x % other.x, y % other.y)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__mod = function(a, b) return a:rem(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator unaryMinus emits __unm metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun unaryMinus(): Vec2 = Vec2(-x, -y)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__unm = function(a) return a:unaryMinus() end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator equals emits __eq metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    override operator fun equals(other: Any?): Boolean = other is Vec2 && x == other.x && y == other.y
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__eq = function(a, b) return a:equals(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator compareTo emits __lt and __le metamethods`() {
        val lua =
            transpileSource(
                """
                class Magnitude(val value: Int) {
                    operator fun compareTo(other: Magnitude): Int = value - other.value
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Magnitude = {}
            Magnitude.__index = Magnitude
            Magnitude.__lt = function(a, b) return a:compareTo(b) < 0 end
            Magnitude.__le = function(a, b) return a:compareTo(b) <= 0 end
            """.trimIndent(),
        )
    }

    @Test
    fun `override toString emits __tostring metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    override fun toString(): String = "(${'$'}x, ${'$'}y)"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__tostring = function(a) return a:toString() end
            """.trimIndent(),
        )
    }

    @Test
    fun `override operator equals emits __eq metamethod`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    override operator fun equals(other: Any?): Boolean = other is Vec2 && x == other.x
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__eq = function(a, b) return a:equals(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator invoke emits __call metamethod`() {
        val lua =
            transpileSource(
                """
                class Multiplier(val factor: Int) {
                    operator fun invoke(x: Int): Int = factor * x
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Multiplier = {}
            Multiplier.__index = Multiplier
            Multiplier.__call = function(a, ...) return a:invoke(...) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator get emits __index function preserving method dispatch`() {
        val lua =
            transpileSource(
                """
                class Matrix(val data: List<Int>) {
                    operator fun get(i: Int): Int = data[i]
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Matrix.__index = function(obj, key)
                local v = rawget(Matrix, key)
                if v ~= nil then return v end
                return obj:get(key)
            end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator set emits __newindex metamethod`() {
        val lua =
            transpileSource(
                """
                class Bag {
                    val items = mutableMapOf<String, Int>()
                    operator fun set(key: String, value: Int) { items[key] = value }
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Bag = {}
            Bag.__index = Bag
            Bag.__newindex = function(obj, k, v) obj:set(k, v) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator plusAssign on object emits colon method call`() {
        val lua =
            transpileSource(
                """
                class CoolCat(val name: String) {
                    var coolPoints: Int = 0
                    operator fun plusAssign(amount: Int) { this.coolPoints += amount }
                }
                fun demo() {
                    val cat = CoolCat("Mittens")
                    cat += 10
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local cat = CoolCat:new("Mittens")
                cat:plusAssign(10)
            end
            """.trimIndent(),
        )
        assertFalse(
            lua.contains("cat = ktox_plusAssign"),
            "object plusAssign must not re-assign via ktox helper",
        )
    }

    @Test
    fun `class with multiple operators emits all corresponding metamethods`() {
        // Uses valid Kotlin syntax: equals needs 'override operator', toString needs 'override'
        // This also validates that the override path triggers __eq and __tostring.
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
                    operator fun minus(other: Vec2): Vec2 = Vec2(x - other.x, y - other.y)
                    operator fun unaryMinus(): Vec2 = Vec2(-x, -y)
                    override operator fun equals(other: Any?): Boolean = other is Vec2 && x == other.x
                    operator fun compareTo(other: Vec2): Int = (x * x + y * y) - (other.x * other.x + other.y * other.y)
                    override fun toString(): String = "(${'$'}x, ${'$'}y)"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__add = function(a, b) return a:plus(b) end
            Vec2.__sub = function(a, b) return a:minus(b) end
            Vec2.__unm = function(a) return a:unaryMinus() end
            Vec2.__eq = function(a, b) return a:equals(b) end
            Vec2.__lt = function(a, b) return a:compareTo(b) < 0 end
            Vec2.__le = function(a, b) return a:compareTo(b) <= 0 end
            Vec2.__tostring = function(a) return a:toString() end
            """.trimIndent(),
        )
    }

    @Test
    fun `class without operator functions emits no metamethods`() {
        val lua =
            transpileSource(
                """
                class Plain(val x: Int) {
                    fun double(): Int = x * 2
                }
                """.trimIndent(),
            )
        assertFalse(lua.contains("__add"), "no operator plus → no __add")
        assertFalse(lua.contains("__sub"), "no operator minus → no __sub")
        assertFalse(lua.contains("__eq"), "no operator equals → no __eq")
    }

    @Test
    fun `operator methods themselves are still emitted as normal functions`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
                }
                """.trimIndent(),
            )
        // The metamethod should be emitted
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__add = function(a, b) return a:plus(b) end
            """.trimIndent(),
        )
        // The actual plus method should also be present for direct method calls
        assertContains(
            lua,
            """
            function Vec2:plus(other)
                return Vec2:new(ktox_wrap32(self.x + other.x), ktox_wrap32(self.y + other.y))
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Collection binary operators routed to ktox helpers
    // -------------------------------------------------------------------------

    @Test
    fun `list plus list using binary operator routes to ktox_plus`() {
        val lua =
            transpileSource(
                """
                fun test(): List<Int> = listOf(1, 2) + listOf(3, 4)
                """.trimIndent(),
            )
        // Full call expression must be present
        assertContains(
            lua,
            """
            function test()
                return ktox_plus({1, 2}, {3, 4})
            end
            """.trimIndent(),
        )
        // Raw Lua table arithmetic must not appear
        assertFalse(lua.contains("{1, 2} + {3, 4}"), "raw table + table must not appear")
        assertFalse(lua.contains("+ {3, 4}"), "raw + operator must not appear")
    }

    @Test
    fun `list plus element using binary operator routes to ktox_plus`() {
        val lua =
            transpileSource(
                """
                fun test(): List<Int> = listOf(1, 2) + 3
                """.trimIndent(),
            )
        // List + ELEMENT is its own overload, and it appends. `ktox_plus` sniffs the right
        // operand's shape instead, which is right for a scalar and wrong for a table-shaped
        // element — it map-merged those and appended nothing (#202).
        assertContains(
            lua,
            """
            function test()
                return ktox_listAppend({1, 2}, 3)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("{1, 2} + 3"), "raw table + scalar must not appear")
    }

    @Test
    fun `list minus element using binary operator routes to ktox_minusElement`() {
        val lua =
            transpileSource(
                """
                fun test(): List<Int> = listOf(1, 2, 3) - 2
                """.trimIndent(),
            )
        // Full call: list - scalar
        assertContains(
            lua,
            """
            function test()
                return ktox_minusElement({1, 2, 3}, 2)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("{1, 2, 3} - 2"), "raw table - scalar must not appear")
    }

    @Test
    fun `map plus pair using binary operator routes to ktox_mapPlusPair`() {
        val lua =
            transpileSource(
                """
                fun test(): Map<String, Int> = mapOf("a" to 1) + ("b" to 2)
                """.trimIndent(),
            )
        // Full call: map + pair — the pair is parenthesised in the output
        assertContains(
            lua,
            """
            function test()
                return ktox_mapPlusPair(ktox_mapOf({{"a", 1}}), (ktox_pairOf("b", 2)))
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("""["a"] = 1} +"""), "raw table + must not appear")
    }

    @Test
    fun `map minus key using binary operator routes to ktox_mapMinusKey`() {
        val lua =
            transpileSource(
                """
                fun test(): Map<String, Int> = mapOf("a" to 1, "b" to 2) - "a"
                """.trimIndent(),
            )
        // Full call: map - key
        assertContains(
            lua,
            """
            function test()
                return ktox_mapMinusKey(ktox_mapOf({{"a", 1}, {"b", 2}}), "a")
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("""} - "a""""), "raw table - must not appear")
    }

    // -------------------------------------------------------------------------
    // += / -= augmented assignment for collections and maps
    // -------------------------------------------------------------------------

    @Test
    fun `list plusAssign listOf emits full ktox_plus assignment (compile-time detected)`() {
        // A READ-ONLY list in a `var`: `+=` is `list = list + other` (on a mutable one it would be ambiguous Kotlin).
        val lua =
            transpileSource(
                """
                fun test() {
                    var list = listOf(1, 2)
                    list += listOf(3, 4)
                }
                """.trimIndent(),
            )
        // Full re-assignment statement: variable = ktox_plus(variable, rhs)
        assertContains(
            lua,
            """
            function test()
                local list = {1, 2}
                list = ktox_plus(list, {3, 4})
            end
            """.trimIndent(),
        )
        // Neither raw Kotlin syntax nor partial Lua arithmetic must appear
        assertFalse(lua.contains("list += "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("list + {"), "raw table + must not appear")
    }

    @Test
    fun `list plusAssign single element emits full ktox_plusAssign assignment`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var list = mutableListOf(1, 2)
                    list += 3
                }
                """.trimIndent(),
            )
        // The STATICALLY-classified element append (#168), IN PLACE: Kotlin's `+=` on a MutableList is plusAssign,
        // so every name holding the list sees the element. The rebinding form this used to pin
        // (`list = ktox_listAppend(list, 3)`) answered a COPY and left every other name behind.
        assertContains(
            lua,
            """
            function test()
                local list = {1, 2}
                ktox_add(list, 3)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("list += "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("list + 3"), "raw arithmetic must not appear")
    }

    @Test
    fun `list minusAssign element emits full ktox_minusAssign assignment`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var list = mutableListOf(1, 2, 3)
                    list -= 2
                }
                """.trimIndent(),
            )
        // IN PLACE, as the `+=` face above: Kotlin's `-=` on a MutableList is minusAssign, which removes the first
        // equal element from THAT list. The rebinding form this used to pin (`list = ktox_minusAssign(list, 2)`)
        // answered a copy ktox_minus built.
        assertContains(
            lua,
            """
            function test()
                local list = {1, 2, 3}
                ktox_remove(list, 2)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("list -= "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("list - 2"), "raw arithmetic must not appear")
    }

    /**
     * On a MUTABLE map Kotlin binds `plusAssign`, which is `put` — IN PLACE. These three tests used
     * to pin the REBINDING form (`m = ktox_mapPlus(m, …)`), and that is what made the write vanish
     * for every map not reached through a local: a parameter, a field, or a captured closure
     * variable kept pointing at the old table. Rebinding stays correct only for a read-only
     * `var m: Map<K, V>`, where Kotlin really does resolve `m = m + pair` (covered below).
     */
    @Test
    fun `map plusAssign pair puts in place on a MutableMap`() {
        // A MutableMap in a `val` (in a `var` the `+=` would be ambiguous Kotlin): core writes the put it is.
        val lua =
            transpileSource(
                """
                fun test() {
                    val m = mutableMapOf("a" to 1)
                    m += "b" to 2
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test()
                local m = ktox_mapOf({{"a", 1}})
                ktox_put(m, "b", 2)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m += "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("m + {"), "raw table + must not appear")
    }

    @Test
    fun `map plusAssign mapOf putAlls in place on a MutableMap`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var m = mutableMapOf("a" to 1)
                    m += mapOf("b" to 2)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test()
                local m = ktox_mapOf({{"a", 1}})
                ktox_putAll(m, ktox_mapOf({{"b", 2}}))
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m += "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("m + {"), "raw table + must not appear")
    }

    @Test
    fun `map minusAssign key removes in place on a MutableMap`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var m = mutableMapOf("a" to 1, "b" to 2)
                    m -= "a"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test()
                local m = ktox_mapOf({{"a", 1}, {"b", 2}})
                ktox_removeKey(m, "a")
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m -= "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("""m - "a""""), "raw arithmetic must not appear")
    }

    /** A READ-ONLY map really is `m = m + pair` in Kotlin, so the rebinding form must survive. */
    @Test
    fun `a read-only map's compound assignment still rebinds`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var m: Map<String, Int> = mapOf("a" to 1)
                    m += "b" to 2
                }
                """.trimIndent(),
            )
        assertContains(lua, """m = ktox_mapPlusPair(m, ktox_pairOf("b", 2))""")
    }

    @Test
    fun `numeric plusAssign is a wrapped re-assignment`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var x = 0
                    x += 5
                }
                """.trimIndent(),
            )
        // Full re-assignment statement
        assertContains(
            lua,
            """
            function test()
                local x = 0
                x = ktox_wrap32(x + 5)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("x += "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("x = x + 5"), "the sum must be wrapped at 32 bits, not stored bare")
    }

    @Test
    fun `numeric minusAssign is a wrapped re-assignment`() {
        val lua =
            transpileSource(
                """
                fun test() {
                    var x = 10
                    x -= 3
                }
                """.trimIndent(),
            )
        // Full re-assignment statement
        assertContains(
            lua,
            """
            function test()
                local x = 10
                x = ktox_wrap32(x - 3)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("x -= "), "augmented-assign syntax must not appear in Lua")
        assertFalse(lua.contains("x = x - 3"), "the difference must be wrapped at 32 bits, not stored bare")
    }

    // -------------------------------------------------------------------------
    // Extension properties
    // -------------------------------------------------------------------------

    @Test
    fun `extension property definition emits getter function with self parameter and body`() {
        val lua =
            transpileSource(
                """
                val String.wordCount: Int
                    get() = this.split(" ").size
                """.trimIndent(),
            )
        // Function signature must use `self` (not a class method or global variable)
        assertContains(
            lua,
            """
            function string_wordCount(self)
                return #(ktox_split(self, " "))
            end
            """.trimIndent(),
        )
        // Must NOT appear as a global variable assignment
        assertFalse(
            lua.contains("wordCount ="),
            "extension property must not be emitted as a global variable",
        )
        // Must NOT use colon-style method syntax
        assertFalse(
            lua.contains("function string_wordCount:"),
            "extension property must not use method colon syntax",
        )
    }

    @Test
    fun `extension property access routes to full getter function call`() {
        val lua =
            transpileSource(
                """
                val String.wordCount: Int
                    get() = this.split(" ").size
                fun test(s: String): Int = s.wordCount
                """.trimIndent(),
            )
        // Call site: return String_wordCount(s)  — receiver passed as argument, no field access
        assertContains(
            lua,
            """
            function test(s)
                return string_wordCount(s)
            end
            """.trimIndent(),
        )
        // Must NOT emit a Lua field access
        assertFalse(lua.contains("s.wordCount"), "extension property access must not be a field access")
        // Must NOT emit colon-call syntax
        assertFalse(lua.contains("s:wordCount"), "extension property access must not use colon syntax")
    }

    @Test
    fun `extension property with block getter emits full function body and correct call site`() {
        val lua =
            transpileSource(
                """
                val String.lastChar: String
                    get() {
                        return this.substring(this.length - 1)
                    }
                fun test(s: String): String = s.lastChar
                """.trimIndent(),
            )
        // Getter function definition
        assertContains(
            lua,
            """
            function string_lastChar(self)
                return ktox_substring(self, ktox_wrap32(#(self) - 1))
            end
            """.trimIndent(),
        )
        // Call site: return string_lastChar(s)
        assertContains(
            lua,
            """
            function test(s)
                return string_lastChar(s)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s.lastChar"), "extension property access must not be a field access")
    }

    @Test
    fun `extension property access in expression emits full getter call`() {
        val lua =
            transpileSource(
                """
                val List<Int>.secondOrNull: Int?
                    get() = if (this.size >= 2) this[1] else null
                fun test(t: List<Int>): Int? = t.secondOrNull
                """.trimIndent(),
            )
        // Getter function signature. The if-expression takes the closure form: the read can be
        // nil, so the compact and/or ternary would be unsound (#80). The index CONVERTS: Kotlin's
        // `this[1]` is the SECOND element — the old golden pinned the unconverted `self[1]`, the
        // very off-by-one that read players[0] in game (pocket2 -toasttest).
        assertContains(
            lua,
            """
            function list_secondOrNull(self)
                return (function()
                    if #(self) >= 2 then
                        return self[(1) + 1]
                    else
                        return nil
                    end
                end)()
            end
            """.trimIndent(),
        )
        // Call site must be a plain function call with receiver as first arg
        assertContains(
            lua,
            """
            function test(t)
                return list_secondOrNull(t)
            end
            """.trimIndent(),
        )
        assertFalse(
            lua.contains("t.secondOrNull"),
            "extension property must be called as a function, not a field",
        )
        assertFalse(lua.contains("t:secondOrNull"), "extension property must not use colon syntax")
    }

    // -------------------------------------------------------------------------
    // Class receiver extension functions and properties
    // -------------------------------------------------------------------------

    // These four asserted the COLON face for a user-class receiver — a method installed on the
    // class table, dispatched through the receiver's metatable. That face was the #247 miscompile:
    // it resolves only for a value the class's own constructor built, and an extension exists
    // precisely because its receivers may not be — pocket2's shared types are all networked
    // snapshots, plain tables the engine's event layer hands over. The free face is what both
    // kinds of receiver can reach, so it is what these now pin, in the same four positions.

    @Test
    fun `extension function on user class emits the free face`() {
        val lua =
            transpileSource(
                """
                class CoolCat(val name: String) {
                    fun sayHello() = println("Hi")
                }
                fun CoolCat.printName() = println(this.name)
                """.trimIndent(),
            )
        // Must be defined as a free function taking the receiver
        assertContains(
            lua,
            """
            function CoolCat_printName(self)
                return println(self.name)
            end
            """.trimIndent(),
        )
        // Must NOT be installed on the class table
        assertFalse(
            lua.contains("function CoolCat:printName"),
            "class extension must not be a metatable method: a networked receiver carries none",
        )
    }

    @Test
    fun `call to class extension function passes the receiver`() {
        val lua =
            transpileSource(
                """
                class CoolCat(val name: String)
                fun CoolCat.printName() = println(this.name)
                fun test(cat: CoolCat) = cat.printName()
                """.trimIndent(),
            )
        // Call site must pass the receiver as the first argument
        assertContains(
            lua,
            """
            function test(cat)
                return CoolCat_printName(cat)
            end
            """.trimIndent(),
        )
        // Must NOT dispatch through the receiver's metatable
        assertFalse(lua.contains("cat:printName"), "class extension call must not be colon dispatch")
    }

    @Test
    fun `extension property on user class emits the free getter`() {
        val lua =
            transpileSource(
                """
                class CoolCat(val name: String)
                val CoolCat.greeting: String
                    get() = "Hello, " + this.name + "!"
                """.trimIndent(),
            )
        // Must be defined as a free function taking the receiver
        assertContains(
            lua,
            """
            function CoolCat_greeting(self)
                return "Hello, " .. self.name .. "!"
            end
            """.trimIndent(),
        )
        // Must NOT be installed on the class table
        assertFalse(
            lua.contains("function CoolCat:greeting"),
            "class extension property must not be a metatable method",
        )
    }

    @Test
    fun `extension property access on user class calls the free getter`() {
        val lua =
            transpileSource(
                """
                class CoolCat(val name: String)
                val CoolCat.greeting: String
                    get() = "Hello, " + this.name + "!"
                fun test(cat: CoolCat): String = cat.greeting
                """.trimIndent(),
            )
        // Call site: CoolCat_greeting(cat)
        assertContains(
            lua,
            """
            function test(cat)
                return CoolCat_greeting(cat)
            end
            """.trimIndent(),
        )
        // Must NOT use field access, and must NOT dispatch through the metatable
        assertFalse(
            lua.contains("cat.greeting"),
            "class extension property access must not be a field access",
        )
        assertFalse(
            lua.contains("cat:greeting"),
            "class extension property access must not be colon dispatch",
        )
    }

    // -------------------------------------------------------------------------
    // All compound-assign operator overloads (generic dispatch via operatorOverloadClasses)
    // -------------------------------------------------------------------------

    @Test
    fun `operator minusAssign on object emits colon method call`() {
        val lua =
            transpileSource(
                """
                class Counter(var value: Int) {
                    operator fun minusAssign(amount: Int) { this.value -= amount }
                }
                fun demo() {
                    val c = Counter(10)
                    c -= 3
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local c = Counter:new(10)
                c:minusAssign(3)
            end
            """.trimIndent(),
        )
        assertFalse(
            lua.contains("c = ktox_minusAssign"),
            "object minusAssign must not re-assign via ktox helper",
        )
    }

    @Test
    fun `operator timesAssign on object emits colon method call`() {
        val lua =
            transpileSource(
                """
                class Scaler(var factor: Int) {
                    operator fun timesAssign(multiplier: Int) { this.factor *= multiplier }
                }
                fun demo() {
                    val s = Scaler(2)
                    s *= 4
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local s = Scaler:new(2)
                s:timesAssign(4)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s = s * 4"), "object timesAssign must not emit raw Lua multiplication")
    }

    @Test
    fun `operator divAssign on object emits colon method call`() {
        val lua =
            transpileSource(
                """
                class Fraction(var num: Int) {
                    operator fun divAssign(divisor: Int) { this.num /= divisor }
                }
                fun demo() {
                    val f = Fraction(12)
                    f /= 3
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local f = Fraction:new(12)
                f:divAssign(3)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("f = f / 3"), "object divAssign must not emit raw Lua division")
    }

    @Test
    fun `operator remAssign on object emits colon method call`() {
        val lua =
            transpileSource(
                """
                class Modular(var value: Int) {
                    operator fun remAssign(mod: Int) { this.value %= mod }
                }
                fun demo() {
                    val m = Modular(17)
                    m %= 5
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local m = Modular:new(17)
                m:remAssign(5)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m = m % 5"), "object remAssign must not emit raw Lua modulo")
    }

    @Test
    fun `class with all compound-assign operator overloads routes all of them generically`() {
        val lua =
            transpileSource(
                """
                class Vec(var x: Int) {
                    operator fun plusAssign(n: Int)  { this.x += n }
                    operator fun minusAssign(n: Int) { this.x -= n }
                    operator fun timesAssign(n: Int) { this.x *= n }
                    operator fun divAssign(n: Int)   { this.x /= n }
                    operator fun remAssign(n: Int)   { this.x %= n }
                }
                fun demo() {
                    val v = Vec(10)
                    v += 1
                    v -= 2
                    v *= 3
                    v /= 4
                    v %= 5
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function demo()
                local v = Vec:new(10)
                v:plusAssign(1)
                v:minusAssign(2)
                v:timesAssign(3)
                v:divAssign(4)
                v:remAssign(5)
            end
            """.trimIndent(),
        )
        // None of the raw re-assignment patterns must appear
        assertFalse(lua.contains("v = ktox_plusAssign"), "plusAssign overload must not use ktox helper")
        assertFalse(lua.contains("v = ktox_minusAssign"), "minusAssign overload must not use ktox helper")
        assertFalse(lua.contains("v = v * 3"), "timesAssign overload must not emit raw multiplication")
        assertFalse(lua.contains("v = v / 4"), "divAssign overload must not emit raw division")
        assertFalse(lua.contains("v = v % 5"), "remAssign overload must not emit raw modulo")
    }

    @Test
    fun `class without compound-assign overloads falls back to default transpilation`() {
        val lua =
            transpileSource(
                """
                fun demo() {
                    var x = 10
                    x += 1
                    x -= 2
                    x *= 3
                    x /= 4
                    x %= 5
                }
                """.trimIndent(),
            )
        // No operator overloads → default scalar behaviour. `x` is an Int local (literal
        // initializer), so `/=` is Kotlin's TRUNCATING division — Lua's `/` would leave 2.5.
        assertContains(
            lua,
            """
            function demo()
                local x = 10
                x = ktox_wrap32(x + 1)
                x = ktox_wrap32(x - 2)
                x = ktox_imul(x, 3)
                x = ktox_wrap32(ktox_idiv(x, 4))
                x = ktox_irem(x, 5)
            end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // Metamethods via BINARY_OPERATOR_METAMETHODS / UNARY_OPERATOR_METAMETHODS maps
    // -------------------------------------------------------------------------

    @Test
    fun `operator times emits __mul metamethod via map`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun times(scalar: Int): Vec2 = Vec2(x * scalar, y * scalar)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__mul = function(a, b) return a:times(b) end
            """.trimIndent(),
        )
    }

    @Test
    fun `operator rem emits __mod metamethod via map`() {
        val lua =
            transpileSource(
                """
                class Vec2(val x: Int, val y: Int) {
                    operator fun rem(other: Vec2): Vec2 = Vec2(x % other.x, y % other.y)
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            Vec2 = {}
            Vec2.__index = Vec2
            Vec2.__mod = function(a, b) return a:rem(b) end
            """.trimIndent(),
        )
    }

    // -------------------------------------------------------------------------
    // KOTLIN_TYPE_TO_LUA_TYPE map: is-checks in when expressions
    // -------------------------------------------------------------------------

    @Test
    fun `is String emits Lua type check via KOTLIN_TYPE_TO_LUA_TYPE map`() {
        val lua =
            transpileSource(
                """
                fun test(x: Any): String = when (x) {
                    is String -> "string"
                    else -> "other"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(x)
                return (function()
                    if type(x) == "string" then
                        return "string"
                    else
                        return "other"
                    end
                end)()
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("is String"), "Kotlin is-check must not appear verbatim in Lua")
    }

    @Test
    fun `is Int emits Lua number type check via KOTLIN_TYPE_TO_LUA_TYPE map`() {
        val lua =
            transpileSource(
                """
                fun test(x: Any): String = when (x) {
                    is Int -> "int"
                    else -> "other"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(x)
                return (function()
                    if (type(x) == "number" and x == math.floor(x)) then
                        return "int"
                    else
                        return "other"
                    end
                end)()
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("is Int"), "Kotlin is Int must not appear verbatim in Lua")
    }

    @Test
    fun `is Boolean emits Lua boolean type check via KOTLIN_TYPE_TO_LUA_TYPE map`() {
        val lua =
            transpileSource(
                """
                fun test(x: Any): String = when (x) {
                    is Boolean -> "bool"
                    else -> "other"
                }
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(x)
                return (function()
                    if type(x) == "boolean" then
                        return "bool"
                    else
                        return "other"
                    end
                end)()
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("is Boolean"), "Kotlin is Boolean must not appear verbatim in Lua")
    }

    // -------------------------------------------------------------------------
    // LENGTH_PROPERTIES / KTOX_TABLE_PROPERTIES / PAIR_INDEX_PROPERTIES maps
    // -------------------------------------------------------------------------

    @Test
    fun `dot size access emits Lua length operator via LENGTH_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(list: List<Int>): Int = list.size
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(list)
                return #(list)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("list.size"), "size must map to # not a field access")
    }

    @Test
    fun `dot length access emits Lua length operator via LENGTH_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(s: String): Int = s.length
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(s)
                return #(s)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("s.length"), "length must map to # not a field access")
    }

    @Test
    fun `dot keys access emits ktox_keys call via KTOX_TABLE_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(m: Map<String, Int>): Set<String> = m.keys
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(m)
                return ktox_keys(m)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m.keys"), "keys must route to ktox_keys not a field access")
    }

    @Test
    fun `dot values access emits ktox_values call via KTOX_TABLE_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(m: Map<String, Int>): Collection<Int> = m.values
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(m)
                return ktox_values(m)
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("m.values"), "values must route to ktox_values not a field access")
    }

    @Test
    fun `Pair dot first accesses index 1 via PAIR_INDEX_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(p: Pair<Int, Int>): Int = p.first
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(p)
                return p[1]
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("p.first"), "Pair.first must map to index [1] not a field access")
    }

    @Test
    fun `Pair dot second accesses index 2 via PAIR_INDEX_PROPERTIES`() {
        val lua =
            transpileSource(
                """
                fun test(p: Pair<Int, Int>): Int = p.second
                """.trimIndent(),
            )
        assertContains(
            lua,
            """
            function test(p)
                return p[2]
            end
            """.trimIndent(),
        )
        assertFalse(lua.contains("p.second"), "Pair.second must map to index [2] not a field access")
    }
}
