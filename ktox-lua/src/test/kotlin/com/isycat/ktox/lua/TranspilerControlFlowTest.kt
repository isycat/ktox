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

class TranspilerControlFlowTest {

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

    private fun transpileSource(source: String, rootNamespace: String): String {
        val file = File(tempDir, "Test.kt").apply { writeText(source) }
        return transpiler.transpile(file, rootNamespace = rootNamespace, allSourceFiles = listOf(file))
    }

    @Test
    fun `if-else statement`() {
        val lua = transpileSource(
            """
            fun check(x: Int) {
                if (x > 0) {
                    return
                } else {
                    return
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function check(x)
                if x > 0 then
                    return
                else
                    return
                end
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `while loop`() {
        val lua = transpileSource(
            """
            fun loop() {
                var i = 0
                while (i < 10) {
                    i = i + 1
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function loop()
                local i = 0
                while i < 10 do
                    i = ktox_wrap32(i + 1)
                end
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `for range loop`() {
        val lua = transpileSource(
            """
            fun countUp() {
                for (i in 0..9) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function countUp()
                for i = 0, 9 do
                    println(i)
                end
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `for until range loop`() {
        val lua = transpileSource(
            """
            fun countUp() {
                for (i in 0 until 10) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 0, 10 - 1 do")
    }

    @Test
    fun `for downTo range loop`() {
        val lua = transpileSource(
            """
            fun countDown() {
                for (i in 5 downTo 1) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 5, 1, -1 do")
    }

    @Test
    fun `for range with step`() {
        val lua = transpileSource(
            """
            fun evens() {
                for (i in 0..10 step 2) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 0, 10, 2 do")
    }

    @Test
    fun `for downTo with step`() {
        val lua = transpileSource(
            """
            fun odds() {
                for (i in 9 downTo 1 step 2) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 9, 1, -2 do")
    }

    @Test
    fun `for range with variable bounds`() {
        val lua = transpileSource(
            """
            fun rangeLoop(start: Int, end: Int) {
                for (i in start..end) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        // `end` is a Lua reserved word, so the parameter is `end_`. This used to pin `for i = start, end do`, beside a
        // `function rangeLoop(start, end)` — neither of which Lua can load.
        assertContains(lua, "function rangeLoop(start, end_)")
        assertContains(lua, "for i = start, end_ do")
    }

    @Test
    fun `for until with variable bound`() {
        val lua = transpileSource(
            """
            fun untilLoop(n: Int) {
                for (i in 0 until n) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "for i = 0, n - 1 do")
    }

    @Test
    fun `trailing lambda is emitted as function argument with correct indentation`() {
        val lua = transpileSource(
            """
            fun test() {
                onGameEvent(DEMO_STOP) { event ->
                    assertType(event.entindex)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                onGameEvent(DEMO_STOP, function(event)
                    return assertType(event.entindex)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `trailing lambda with ReplaceReferencesWithLiteral inlines correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("demo_stop")
            val DEMO_STOP: String = ""
            fun test() {
                onGameEvent(DEMO_STOP) { event ->
                    assertType(event.entindex)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                onGameEvent("demo_stop", function(event)
                    return assertType(event.entindex)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `nested trailing lambdas indent correctly`() {
        val lua = transpileSource(
            """
            fun test() {
                outer { x ->
                    inner { y ->
                        doThing(y)
                    }
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function test()
                outer(function(x)
                    return inner(function(y)
                        return doThing(y)
                    end)
                end)
            end
        """.trimIndent().trim()
        )
    }

    @Test
    fun `inline function param handled and indented correctly`() {
        val lua = transpileSource(
            """
            import com.isycat.ktox.annotations.ReplaceReferencesWithLiteral
            @ReplaceReferencesWithLiteral("test_event")
            val TEST_EVENT: String = ""
            
            fun justDoingThingsOkay() {
                listenForEvent(TEST_EVENT)
                onGameEvent(TEST_EVENT) { event ->
                    assertType<EntityIndex>(event.entindex)
                }
            }
            """.trimIndent()
        )
        val expected = """
            function justDoingThingsOkay()
                listenForEvent("test_event")
                onGameEvent("test_event", function(event)
                    return assertType(event.entindex)
                end)
            end
        """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `events compile test successfully transpiles`() {
        val lua = transpileSource(
            """
            private fun compileTest() {
                listenToGameEvent(
                    "npc_spawned",
                    { event ->
                        assertType<EntityIndex>((event as NpcSpawned).entindex)
                    },
                    null,
                )
            
                val gameMode = GameModeTest()
                listenToGameEvent("npc_spawned", { event -> gameMode.npcSpawned(event as NpcSpawned) }, gameMode)
                onGameEvent(NPC_SPAWNED, gameMode) { event: NpcSpawned ->
                    gameMode.npcSpawned(event)
                }
            
                fireGameEvent(
                    "game_event", NpcSpawned(
                        entindex = EntityIndex(1),
                        is_respawn = 0
                    )
                )
                fireGameEventLocal(
                    "game_event", NpcSpawned(
                        entindex = EntityIndex(1),
                        is_respawn = 0
                    )
                )
            
                CustomGameEventManager.registerListener(
                    "objectd_event"
                ) { _, e ->
                    assertType<String>(e.foo)
                }
            }
            """.trimIndent()
        )
        val expected = """
            function compileTest()
                ListenToGameEvent("npc_spawned", function(event)
                    return assertType((event).entindex)
                end, nil)
                local gameMode = GameModeTest:new()
                ListenToGameEvent("npc_spawned", function(event)
                    return gameMode:npcSpawned(event)
                end, gameMode)
                onGameEvent(NPC_SPAWNED, gameMode, function(event)
                    return gameMode:npcSpawned(event)
                end)
                fireGameEvent("game_event", NpcSpawned:new(EntityIndex:new(1), 0))
                fireGameEventLocal("game_event", NpcSpawned:new(EntityIndex:new(1), 0))
                CustomGameEventManager:registerListener("objectd_event", function(_, e)
                    return assertType(e.foo)
                end)
            end
        """.trimIndent()
        assertContains(lua, expected)
    }

    @Test
    fun `main transpiles into script correctly`() {
        val lua = transpileSource(
            """
            private fun objectTest() {
                val playerController = Convars.commandClient
                val testClient: CDOTAPlayerController = playerController
            }
            
            fun main() {
                objectTest()
                val floaty = Convars.getFloat("blaa")
                val testFloat: Float = floaty!!
            }
            """.trimIndent()
        )
        val expected = """
            function objectTest()
                local playerController = Convars.commandClient
                local testClient = playerController
            end

            local function main()
                objectTest()
                local floaty = Convars:getFloat("blaa")
                local testFloat = ktox_notNull(floaty)
            end

            -- Auto-generated call to main function
            main()
        """.trimIndent()
        
        val actualLines = lua.split("\n").map { it.trimEnd() }
        val expectedLines = expected.split("\n").map { it.trimEnd() }
        
        // Find where the block starts in actual output
        val startIndex = actualLines.indexOfFirst { it.startsWith("function objectTest()") }
        assertTrue(startIndex != -1, "Could not find start of expected block in output:\n$lua")
        
        var expectedIdx = 0
        var actualIdx = startIndex
        while (expectedIdx < expectedLines.size) {
            val expectedLine = expectedLines[expectedIdx]
            val actualLine = actualLines.getOrNull(actualIdx) ?: ""
            
            // Skip empty lines in actual if expected is not empty, or vice versa if we want to be fuzzy
            // But let's be strict but skip the blank line before comment if it's bothering us
            if (expectedLine.isEmpty() && actualLine.isEmpty()) {
                expectedIdx++
                actualIdx++
                continue
            }
            
            if (expectedLine.isEmpty()) {
                expectedIdx++
                continue
            }
            
            if (actualLine.isEmpty()) {
                actualIdx++
                continue
            }

            kotlin.test.assertEquals(expectedLine, actualLine, "Line mismatch at expected index $expectedIdx, actual index $actualIdx")
            expectedIdx++
            actualIdx++
        }
    }

    @Test
    fun `defaultScript inlines body as top-level statements`() {
        val lua = transpileSource(
            """
            private fun helper() {}
            fun defaultScript() {
                helper()
                val x = 42
            }
            """.trimIndent()
        )
        assertContains(
            lua, """
            function helper()
            end

            helper()
            local x = 42
        """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Lambda implicit returns
    // -------------------------------------------------------------------------

    @Test
    fun `single-expression lambda body has implicit return`() {
        val lua = transpileSource(
            """
            fun test() {
                val square = { x: Int -> x * x }
            }
            """.trimIndent()
        )
        assertContains(lua, "function(x)")
        assertContains(lua, "return ktox_imul(x, x)")
    }

    @Test
    fun `multi-statement lambda last expression is implicit return`() {
        val lua = transpileSource(
            """
            fun test() {
                val compute = { x: Int ->
                    val doubled = x * 2
                    doubled + 1
                }
            }
            """.trimIndent()
        )
        assertContains(lua, "local doubled = ktox_imul(x, 2)")
        assertContains(lua, "return ktox_wrap32(doubled + 1)")
    }

    @Test
    fun `lambda with null-safe chain as implicit return desugars with return`() {
        val lua = transpileSource(
            """
            class Calculator {
                fun add(a: Int, b: Int): Int = a + b
            }

            fun test(calc: Calculator?) {
                val get = { calc?.add(3, 7) ?: -1 }
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = calc")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0:add(3, 7) or nil")
        assertContains(lua, "if __t1 ~= nil then")
        assertContains(lua, "return __t1")
        assertContains(lua, "return -1")
    }

    @Test
    fun `lambda with null-safe chain without elvis has return`() {
        val lua = transpileSource(
            """
            class Foo(val b: Int)

            fun test(a: Foo?) {
                val get = { a?.b }
            }
            """.trimIndent()
        )
        assertContains(lua, "local __t0 = a")
        assertContains(lua, "local __t1 = (__t0 ~= nil) and __t0.b or nil")
        assertContains(lua, "return __t1")
        assertFalse(lua.contains("if __t1 ~= nil"), "no elvis -> no if block")
    }

    @Test
    fun `lambda with var declaration as last statement does not add return`() {
        val lua = transpileSource(
            """
            fun test() {
                val init = { val x = 42 }
            }
            """.trimIndent()
        )
        assertContains(lua, "local x = 42")
        assertFalse(lua.contains("return local"), "var declaration should not be returned")
    }

    @Test
    fun `zero-arg lambda with function call as last statement returns call result`() {
        val lua = transpileSource(
            """
            fun test() {
                val get = { getValue() }
            }
            """.trimIndent()
        )
        assertContains(lua, "return getValue()")
    }

    // -------------------------------------------------------------------------
    // continue statement (Lua 5.2+ goto emulation)
    // -------------------------------------------------------------------------

    @Test
    fun `continue in while loop emits goto continue and label`() {
        val lua = transpileSource(
            """
            fun test() {
                var i = 0
                while (i < 10) {
                    i++
                    if (i == 5) continue
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                local i = 0
                while i < 10 do
                    i = ktox_wrap32(i + 1)
                    if i == 5 then
                        goto continue
                    end
                    ::continue::
                end
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `continue in for loop emits goto continue and label`() {
        val lua = transpileSource(
            """
            fun test() {
                for (i in 1..10) {
                    if (i == 5) continue
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                for i = 1, 10 do
                    if i == 5 then
                        goto continue
                    end
                    println(i)
                    ::continue::
                end
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `for loop without continue has no continue label`() {
        val lua = transpileSource(
            """
            fun test() {
                for (i in 1..10) {
                    println(i)
                }
            }
            """.trimIndent()
        )
        assertFalse(lua.contains("::continue::"), "loop without continue must not emit label")
        assertFalse(lua.contains("goto continue"), "loop without continue must not emit goto")
    }

    @Test
    fun `nested loops only inner gets continue label`() {
        val lua = transpileSource(
            """
            fun test() {
                for (i in 1..5) {
                    for (j in 1..5) {
                        if (j == 3) continue
                    }
                }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                for i = 1, 5 do
                    for j = 1, 5 do
                        if j == 3 then
                            goto continue
                        end
                        ::continue::
                    end
                end
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // run scope function
    // -------------------------------------------------------------------------

    @Test
    fun `standalone run block emits IIFE`() {
        val lua = transpileSource(
            """
            fun test(): Int {
                return run { 42 }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return (function()
                    return 42
                end)()
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `receiver run emits self-calling lambda with receiver as self`() {
        val lua = transpileSource(
            """
            fun test(s: String): Int {
                return s.run { length }
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(s)
                return (function(self)
                    return #(self)
                end)(s)
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Destructuring declarations
    // -------------------------------------------------------------------------

    @Test
    fun `destructuring declaration unpacks pair to indexed locals`() {
        val lua = transpileSource(
            """
            fun test(pair: Pair<Int, Int>) {
                val (a, b) = pair
                println(a + b)
            }
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(pair)
                local __ktox_d = pair
                local a = __ktox_d[1]
                local b = __ktox_d[2]
                println(ktox_wrap32(a + b))
            end
            """.trimIndent().trim()
        )
    }

    // -------------------------------------------------------------------------
    // Numeric literal conversions
    // -------------------------------------------------------------------------

    @Test
    fun `binary integer literal is converted to decimal`() {
        val lua = transpileSource(
            """
            fun test(): Int = 0b1010
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return 10
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("0b"), "binary literal prefix must not appear in Lua output")
    }

    @Test
    fun `long literal L suffix is stripped`() {
        val lua = transpileSource(
            """
            fun test(): Long = 42L
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test()
                return 42
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("42L"), "Long L suffix must not appear in Lua output")
    }

    @Test
    fun `float literal f suffix is stripped`() {
        val lua = transpileSource(
            """
            fun test(): Float = 3.14f
            """.trimIndent()
        )
        // The value a lua number holds is the Float's own: `3.14f` is 3.140000104904175, and the double named
        // `3.14` is a different number that a comparison would answer false to (LuaFloatPrecisionTest).
        assertContains(
            lua,
            """
            function test()
                return 3.140000104904175
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("3.14f"), "Float f suffix must not appear in Lua output")
    }

    // -------------------------------------------------------------------------
    // is / !is checks
    // -------------------------------------------------------------------------

    @Test
    fun `is check on primitive String emits Lua type() comparison`() {
        val lua = transpileSource(
            """
            fun test(x: Any): Boolean = x is String
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return type(x) == "string"
            end
            """.trimIndent().trim()
        )
        assertFalse(lua.contains("is String"), "Kotlin is-check must not appear verbatim in Lua")
    }

    @Test
    fun `is check on user-defined class emits ktox_isinstance`() {
        val lua = transpileSource(
            """
            class Foo
            fun test(x: Any): Boolean = x is Foo
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return ktox_isinstance(x, Foo)
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `negated is check on user-defined class wraps in not()`() {
        val lua = transpileSource(
            """
            class Bar
            fun test(x: Any): Boolean = x !is Bar
            """.trimIndent()
        )
        assertContains(
            lua,
            """
            function test(x)
                return not (ktox_isinstance(x, Bar))
            end
            """.trimIndent().trim()
        )
    }

    @Test
    fun `elvis with return in a local property lowers to a guard, not ktox_elvis`() {
        val lua = transpileSource(
            """
            fun f(x: String?) {
                val y = x ?: return
                println(y)
            }
            """.trimIndent()
        )
        assertContains(lua, "local y = x")
        assertContains(lua, "if y == nil then")
        assertFalse(
            lua.contains("ktox_elvis"),
            "an elvis whose RHS is `return` must not be lowered to a ktox_elvis(...) expression",
        )
    }

    @Test
    fun `elvis with return as a bare statement lowers to a guard`() {
        val lua = transpileSource(
            """
            fun f(x: String?) {
                x ?: return
                println(x)
            }
            """.trimIndent()
        )
        // Core lowers the bare jump-elvis to an ordinary `if (x == null) return`; lua's
        // comparison rendering parenthesizes and/or-chain operands where needed (#90).
        assertContains(lua, "if x == nil then")
        assertFalse(lua.contains("ktox_elvis"), "bare `x ?: return` must not use ktox_elvis")
    }

    @Test
    fun `elvis with throw in a local property lowers to a guard`() {
        val lua = transpileSource(
            """
            fun f(x: String?): String {
                val y = x ?: throw RuntimeException("nope")
                return y
            }
            """.trimIndent()
        )
        assertContains(lua, "local y = x")
        assertContains(lua, "if y == nil then")
        assertFalse(
            lua.contains("ktox_elvis(x, error"),
            "an elvis whose RHS is `throw` must not be lowered to a ktox_elvis(...) expression",
        )
    }

    @Test
    fun `safe-call chain with a jump elvis bound to a local guards instead of assigning the jump`() {
        val lua = transpileSource(
            """
            fun f(x: String?): Int {
                val y = x?.length ?: return -1
                return y
            }
            """.trimIndent()
        )
        // The null-safe-chain path must emit the jump as a statement in the null branch, never
        // `y = return -1` (a statement assigned as a value — invalid Lua).
        assertContains(lua, "return -1")
        assertFalse(
            lua.contains("= return"),
            "a jump elvisDefault in a null-safe chain must be a statement, not `y = return`:\n$lua",
        )
    }

    @Test
    fun `anonymous function expression transpiles to a function value`() {
        val lua = transpileSource(
            """
            external fun onEvent(cb: Function<Unit>)
            external fun doThing(x: Int)
            fun setup() {
                onEvent(fun(a: Int, b: Int) {
                    doThing(b)
                })
            }
            """.trimIndent(),
        )
        assertContains(lua, "function(a, b)")
        assertContains(lua, "doThing(b)")
    }

    @Test
    fun `safe-qualified assignment guards the receiver instead of assigning to a safe-call read`() {
        val lua =
            transpileSource(
                """
                class Box { var value: Int = 0 }
                fun set(b: Box?) {
                    b?.value = 5
                }
                """.trimIndent(),
            )
        // `b?.value = 5` must lower to a null-guarded write, not an assignment to a safe-call read.
        assertContains(lua, "if b ~= nil then b.value = 5 end")
    }

    @Test
    fun `external struct constructor lowers to a Lua table, not a new call`() {
        val file = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import com.example.ext.DamageOptions
                external fun apply(o: DamageOptions)
                fun f(v: String) {
                    apply(DamageOptions(victim = v, damage = 100))
                }
                """.trimIndent(),
            )
        }
        // DamageOptions is in a skip-require package → external, no transpiled Lua class → table literal.
        val lua = transpiler.transpile(file, skipRequirePackages = setOf("com.example.ext"), allSourceFiles = listOf(file))
        assertContains(lua, "victim = v")
        assertContains(lua, "damage = 100")
        assertFalse(lua.contains("DamageOptions:new"), "external struct must not emit :new:\n$lua")
    }

    @Test
    fun `elvis-jump nested in an argument is hoisted to the statement form`() {
        // The jump RHS has no expression-position Lua rendering — `sink(ktox_elvis(x, return))` is
        // invalid Lua that only the consumer's load-check caught. It is valid KOTLIN, though, so core
        // hoists it into the statement form a person would write by hand rather than refusing it.
        val lua =
            transpileSource(
                """
                external fun sink(x: String)
                fun g(x: String?) {
                    sink(x ?: return)
                }
                """.trimIndent(),
            )
        assertFalse(lua.contains("ktox_elvis("), "the jump must not survive as an elvis call: " + lua)
        assertContains(lua, "if ", message = "the hoist lowers to a null guard: " + lua)
        assertContains(lua, "return", message = "the jump itself must survive: " + lua)
        assertContains(lua, "sink(", message = "and the call still happens: " + lua)
    }

    @Test
    fun `elvis-jump behind a short-circuit is still refused`() {
        // Hoisting out of the right of `||` would run the LHS unconditionally and CHANGE the program,
        // so that one keeps the loud refusal — a build that stops beats a quiet change of meaning.
        val message =
            kotlin.test.assertFailsWith<com.isycat.ktox.core.KtoxUnsupportedException> {
                transpileSource(
                    """
                    external fun sink(x: String)
                    fun g(b: Boolean, x: String?): Boolean {
                        return b || (x ?: return false).isNotEmpty()
                    }
                    """.trimIndent(),
                )
            }.message ?: ""
        assertContains(message, "STATEMENT position")
    }
}
