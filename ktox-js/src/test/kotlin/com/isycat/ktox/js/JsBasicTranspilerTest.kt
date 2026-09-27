package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsBasicTranspilerTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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

    @Test
    fun `safe-call let is inlined, not emitted as a nonexistent let method`() {
        val js =
            transpileSource(
                """
                fun f(x: Int?) {
                    x?.let { println(it) }
                }
                """.trimIndent(),
            )
        // `.let` has no JS method form — `x?.let { }` must inline to a guarded IIFE, never `x.let(...)`.
        assertFalse(js.contains(".let("), "?.let must be inlined, not a .let() call:\n$js")
        assertContains(js, "!= null")
    }

    @Test
    fun `invoking a function-type parameter emits a plain call, not an invoke-extension`() {
        val js =
            transpileSource(
                """
                fun run(onClick: () -> Unit) {
                    onClick()
                }
                """.trimIndent(),
            )
        assertContains(js, "onClick()")
        // Must NOT route a real function type through the operator-invoke extension path
        // (which mangled `() -> Unit` into names like `______Unit_N_ext_invoke`).
        assertFalse(js.contains("_N_ext_invoke"), "function type must invoke directly:\n$js")
        assertFalse(js.contains("______"), "mangled function-type name leaked:\n$js")
    }

    @Test
    fun `invoking a function-type parameter with args emits a plain call`() {
        val js =
            transpileSource(
                """
                fun run(handler: (Int) -> Unit) {
                    handler(42)
                }
                """.trimIndent(),
            )
        assertContains(js, "handler(42)")
        assertFalse(js.contains("_N_ext_invoke"), "function type must invoke directly:\n$js")
    }

    @Test
    fun `invoking a lambda-literal local emits a plain call, never a bare invoke global`() {
        // pocket2 MoveSelector shape (#81): a local `val f = { p: Panel -> … }` has no
        // resolvable CLASS name, and the old fallback emitted `invoke(f, arg)` — an
        // Uncaught ReferenceError, since no `invoke` global exists.
        val js =
            transpileSource(
                """
                fun build(tag: String) {
                    val createButton = { suffix: String ->
                        println(tag + suffix)
                    }
                    createButton("-remove")
                }
                """.trimIndent(),
            )
        assertContains(js, """createButton("-remove")""")
        assertFalse(
            Regex("""(?<![.\w])invoke\(""").containsMatchIn(js),
            "#81: bare invoke() global leaked:\n$js",
        )
    }

    @Test
    fun `simple top-level function`() {
        val js = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello"
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function greet(name) {
                return "Hello";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `void function`() {
        val js = transpileSource(
            """
            fun doNothing() {}
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function doNothing() {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `val local variable`() {
        val js = transpileSource(
            """
            fun foo() {
                val x = 42
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function foo() {
                const x = 42;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `var local variable`() {
        val js = transpileSource(
            """
            fun foo() {
                var x = 0
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function foo() {
                let x = 0;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `null literal becomes null`() {
        val js = transpileSource(
            """
            fun foo(): String? {
                return null
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function foo() {
                return null;
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("std::nullopt"), "null must not become std::nullopt")
        assertFalse(js.contains("nil"), "null must not become nil")
    }

    @Test
    fun `if-else statement`() {
        val js = transpileSource(
            """
            fun abs(x: Int): Int {
                if (x < 0) {
                    return -x
                } else {
                    return x
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function abs(x) {
                if (x < 0) {
                    return ((-x) | 0);
                }
                else {
                    return x;
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `for loop over range`() {
        val js = transpileSource(
            """
            fun countUp(n: Int) {
                for (i in 1..n) {
                    println(i)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function countUp(n) {
                for (let i = 1; i <= n; i++) {
                    console.log(i);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `for loop over collection`() {
        val js = transpileSource(
            """
            fun printItems(items: List<String>) {
                for (item in items) {
                    println(item)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function printItems(items) {
                for (const item of items) {
                    console.log(item);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `while loop`() {
        val js = transpileSource(
            """
            fun countdown(n: Int) {
                var i = n
                while (i > 0) {
                    i--
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function countdown(n) {
                let i = n;
                while (i > 0) {
                    i = ((i - 1) | 0);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `equality uses triple equals`() {
        val js = transpileSource(
            """
            fun isEqual(a: Int, b: Int): Boolean {
                return a == b
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function isEqual(a, b) {
                return a === b;
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("a == b"), "Kotlin == must map to JS ===")
    }

    @Test
    fun `inequality uses triple not-equals`() {
        val js = transpileSource(
            """
            fun notEqual(a: Int, b: Int): Boolean {
                return a != b
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function notEqual(a, b) {
                return a !== b;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `string template with interpolation uses template literal`() {
        val js = transpileSource(
            """
            fun greet(name: String): String {
                return "Hello, ${'$'}name!"
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function greet(name) {
                return `Hello, ${'$'}{name}!`;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `plain string without interpolation uses double quotes`() {
        val js = transpileSource(
            """
            fun hello(): String {
                return "Hello"
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function hello() {
                return "Hello";
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `top-level val property`() {
        val js = transpileSource(
            """
            val CONSTANT = 42
            """.trimIndent(),
        )
        assertContains(js, "const CONSTANT = 42;")
    }

    @Test
    fun `top-level var property`() {
        val js = transpileSource(
            """
            var counter = 0
            """.trimIndent(),
        )
        assertContains(js, "let counter = 0;")
    }

    @Test
    fun `package declaration emitted as comment`() {
        val js = transpileSource(
            """
            package com.example
            fun foo() {}
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            // package: com.example

            import "./ktox_lib.js";

            function foo() {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `elvis operator lowers to an ES2017-safe IIFE on the default (old-V8) target`() {
        // The default JsEnvConfig has useOptionalChaining = false (Dota 2 Panorama and other
        // older V8 engines), where ES2020 `??` is unsupported — so elvis must lower to an IIFE
        // that evaluates the left side once and falls back via a `== null` check.
        val js = transpileSource(
            """
            fun getOrDefault(x: String?): String {
                return x ?: "default"
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function getOrDefault(x) {
                return ((__elvis) => __elvis != null ? __elvis : "default")(x);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `try-catch block`() {
        val js = transpileSource(
            """
            fun safe() {
                try {
                    val x = 1
                } catch (e: Exception) {
                    println(e)
                }
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function safe() {
                try {
                    const x = 1;
                }
                catch (e) {
                    if (!(ktox_exception_matches(e, "Exception"))) {
                        throw e;
                    }
                    console.log(e);
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `until as expression emits ktox_rangeUntil`() {
        val js = transpileSource(
            """
            fun test(n: Int) {
                val r = 0 until n
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test(n) {
                const r = ktox_rangeUntil(0, n);
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("0 until n"), "must not emit Kotlin infix syntax in JS output")
    }

    @Test
    fun `downTo as expression emits ktox_rangeDownTo`() {
        val js = transpileSource(
            """
            fun test(n: Int) {
                val r = n downTo 1
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test(n) {
                const r = ktox_rangeDownTo(n, 1);
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("n downTo 1"), "must not emit Kotlin infix syntax in JS output")
    }

    @Test
    fun `dotdot range as expression emits ktox_rangeTo`() {
        val js = transpileSource(
            """
            fun test(n: Int) {
                val r = 0..n
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test(n) {
                const r = ktox_rangeTo(0, n);
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `lambda inside function body has correct indentation`() {
        val js = transpileSource(
            """
            fun test() {
                listOf(1, 2, 3).forEach { println(it) }
            }
            """.trimIndent(),
        )
        val expected = """
            function test() {
                [1, 2, 3].forEach((it) => {
                    console.log(it);
                });
            }
        """.trimIndent().trim()
        assertContains(js.trimIndent().trim(), expected)
    }

    @Test
    fun `lambda body closing brace aligns with call site`() {
        val js = transpileSource(
            """
            fun test() {
                val result = listOf(1, 2, 3).map { it * 2 }
            }
            """.trimIndent(),
        )
        // closing }) must be at function-body indent (4 spaces), not column 0
        assertFalse(
            js.contains("\n})"),
            "closing }) must not appear at column 0; expected indented closing brace",
        )
    }

    @Test
    fun `listOf transpiles to native JS array literal`() {
        val js = transpileSource(
            """
            fun test(): List<Int> = listOf(1, 2, 3)
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                return [1, 2, 3];
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `emptyList transpiles to empty native JS array`() {
        val js = transpileSource(
            """
            fun test(): List<String> = emptyList()
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                return [];
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `mutableListOf transpiles to native JS array literal`() {
        val js = transpileSource(
            """
            fun test(): MutableList<String> = mutableListOf("a", "b")
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                return ["a", "b"];
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `listOfNotNull filters null values`() {
        val js = transpileSource(
            """
            fun test(x: String?): List<String> = listOfNotNull(x)
            """.trimIndent(),
        )
        assertContains(js, "[x].filter((it) => it != null)")
    }

    @Test
    fun `top-level println maps to console log`() {
        val js = transpileSource(
            """
            fun test() {
                println("hello")
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function test() {
                console.log("hello");
            }
            """.trimIndent(),
        )
        assertFalse(js.contains("println("), "println must not appear in normal JS output")
    }

    @Test
    fun `top-level print maps to process stdout write`() {
        val js = transpileSource(
            """
            fun test() {
                print("hello")
            }
            """.trimIndent(),
        )
        assertContains(js, "process.stdout.write(\"hello\")")
        assertFalse(js.contains("print(\"hello\")"), "print must be remapped in normal JS output")
    }

    @Test
    fun `extension function gets scoped name`() {
        val js = transpileSource(
            """
            fun String.shout(): String = this + "!"

            fun test(s: String) {
                val result = s.shout()
            }
            """.trimIndent(),
        )
        // Declaration must use scoped name
        assertContains(js, "function String_N_ext_shout(self)")
        // Call site must use the same scoped name
        assertContains(js, "String_N_ext_shout(s)")
        // Must not use plain global name
        assertFalse(js.contains("function shout("), "Extension function must use scoped name")
    }

    @Test
    fun `NativeName extension function suppresses declaration but renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName

            @NativeName("FindChild")
            fun Any.findChild(id: String): Any? = null

            fun test(panel: Any) {
                val child = panel.findChild("child_id")
            }
            """.trimIndent(),
        )
        // Declaration must NOT be emitted — FindChild already exists in the native environment
        assertFalse(js.contains("function FindChild("), "@NativeName extension must not emit a declaration")
        assertFalse(js.contains("function findChild("), "@NativeName extension must not emit a declaration")
        // Call site MUST use the native name
        assertContains(
            js,
            """
            function test(panel) {
                const child = panel.FindChild("child_id");
            }
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `NativeName NORMAL extension function emits definition with native name and renames call sites`() {
        val js = transpileSource(
            """
            import com.isycat.ktox.annotations.NativeName
            import com.isycat.ktox.annotations.TranspileBehavior

            @NativeName("Shout", TranspileBehavior.NORMAL)
            fun String.shout(): String = this + "!"

            fun test(s: String) {
                val result = s.shout()
            }
            """.trimIndent(),
        )
        // Declaration IS emitted, using the native name directly (no receiver-type scoping)
        assertContains(
            js,
            """
            function Shout(self) {
                return self + "!";
            }
            """.trimIndent().trim(),
        )
        // Call site routes to receiver.NativeName() — same convention as NONE
        assertContains(
            js,
            """
            function test(s) {
                const result = s.Shout();
            }
            """.trimIndent().trim(),
        )
        // Must not use a scoped or Kotlin name
        assertFalse(js.contains("String_N_ext_Shout"), "Receiver-scoped name must not be used")
        assertFalse(js.contains("function shout("), "Kotlin name must not be used for declaration")
    }

    @Test
    fun `safe call uses ternary by default (pre-ES2020)`() {
        val js = transpileSource(
            """
            fun test(s: String?) {
                val len = s?.length
            }
            """.trimIndent(),
        )
        // Default is pre-ES2020 compat: must use ternary, not ?.
        assertFalse(js.contains("?."), "Optional chaining must not be used by default")
        assertContains(js, "s != null")
    }

    @Test
    fun `unsigned integer types map to number in TypeScript`() {
        val js = transpileSource(
            """
            fun foo(a: UInt, b: ULong, c: UShort, d: UByte) {}
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function foo(a, b, c, d) {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `unsigned integer literals have suffix stripped`() {
        val js = transpileSource(
            """
            fun foo() {
                val a = 42u
                val b = 100uL
                val c = 255U
            }
            """.trimIndent(),
        )
        assertContains(
            js,
            """
            function foo() {
                const a = 42;
                const b = 100;
                const c = 255;
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `object literal emits property and method members`() {
        val js = transpileSource(
            """
            interface Listener {
                var count: Int
                fun onEvent()
            }

            fun use(): Listener {
                return object : Listener {
                    override var count = 1
                    override fun onEvent() {
                        count = count + 1
                    }
                }
            }
            """.trimIndent(),
        )
        // Initialised property → key: value entry.
        assertContains(js, "count: 1")
        // Function member → method-shorthand entry (not dropped).
        assertContains(js, "onEvent() {")
    }

    @Test
    fun `scalar minOf maxOf map to Math min max`() {
        // minOf/maxOf are auto-imported (kotlin.comparisons) — no import directive present.
        val js = transpileSource(
            """
            fun test(a: Int, b: Int, c: Int): Int = minOf(a, b) + maxOf(a, b, c)
            """.trimIndent(),
        )
        assertContains(js, "Math.min(a, b)")
        assertContains(js, "Math.max(a, b, c)")
    }

    @Test
    fun `coerceAtMost and coerceAtLeast map to Math min max`() {
        val js = transpileSource(
            """
            fun f(x: Int): Int = x.coerceAtMost(10).coerceAtLeast(0)
            """.trimIndent(),
        )
        assertContains(js, "Math.min(x, 10)")
        assertContains(js, "Math.max(")
    }

    @Test
    fun `bare assignmentless elvis return lowers to a null-guard statement`() {
        // `x ?: return` with NO assignment — the idiomatic early-bail; must guard, never
        // evaluate as a dangling elvis expression.
        val js = transpileSource(
            """
            fun f(x: String?) {
                x ?: return
                println(x)
            }
            """.trimIndent(),
        )
        assertContains(js, "if (x == null)")
        assertFalse(js.contains("__elvis"), "bare `x ?: return` must not render the elvis helper:\n$js")
    }

    @Test
    fun `bare assignmentless elvis throw lowers to a null-guard statement`() {
        val js = transpileSource(
            """
            fun f(x: String?) {
                x ?: throw Exception("missing")
                println(x)
            }
            """.trimIndent(),
        )
        assertContains(js, "if (x == null)")
        assertFalse(js.contains("__elvis"), "bare `x ?: throw` must not render the elvis helper:\n$js")
    }

    @Test
    fun `a when STATEMENT inside a lambda body stays inside the lambda`() {
        // #142: a subject-less `when {}` statement mid-lambda routed through the context's
        // writer — hoisted ABOVE the chain into the enclosing function.
        val js = transpileSource(
            """
            fun score(xs: List<Int>): List<Int> {
                return xs.map { v ->
                    var p = 0
                    when {
                        v > 10 -> p += 100
                        else -> p += 1
                    }
                    p
                }
            }
            """.trimIndent(),
        )
        val mapAt = js.indexOf(".map(")
        val whenAt = js.indexOf("v > 10")
        assertTrue(mapAt >= 0 && whenAt >= 0, "#142: expected a map call and the when condition:\n$js")
        assertTrue(whenAt > mapAt, "#142: the when body escaped the lambda:\n$js")
    }

    @Test
    fun `as-safe-cast to a value class discriminates by underlying typeof`() {
        // #143: value classes elide — `instanceof AccPercent` references an undefined
        // binding and the cast would be null ALWAYS. Must typeof-discriminate like `is`.
        val js = transpileSource(
            """
            sealed interface Acc

            @JvmInline
            value class AccPercent(val value: Int) : Acc

            fun f(a: Acc): Int {
                val p = (a as? AccPercent)?.value
                return p ?: -1
            }
            """.trimIndent(),
        )
        // An Int underlying value is the whole-number kind: `2.5 as? AccPercent` is null.
        assertContains(js, "ktox_isKind(__v, \"int\")")
        assertFalse(js.contains("instanceof AccPercent"), "#143: no instanceof on an elided value class:\n$js")
    }

    @Test
    fun `an else-less when EXPRESSION emits a loud NoWhenBranchMatched fallback`() {
        // #150: out-of-vocabulary runtime values must throw like Kotlin's
        // NoWhenBranchMatchedException, never fall through to undefined.
        val js = transpileSource(
            """
            enum class Code {
                ALPHA,
                BETA,
            }

            fun pick(c: Code): Int =
                when (c) {
                    Code.ALPHA -> 1
                    Code.BETA -> 2
                }
            """.trimIndent(),
        )
        assertContains(js, "NoWhenBranchMatched")
        // Kotlin throws NoWhenBranchMatchedException, a RuntimeException: a bare Error is taken by every clause
        // or by none of the typed ones, and neither is what Kotlin does.
        assertContains(js, "throw ktox_exception(\"NoWhenBranchMatchedException\"")
    }

    @Test
    fun `when with a bound subject variable renders the binding as a local`() {
        // #154: `when (val x = f())` — the subject is a KtProperty, not an expression;
        // it binds as an ordinary local the branches then compare against.
        val js = transpileSource(
            """
            fun label(x: Int): String =
                when (val doubled = x * 2) {
                    4 -> "four"
                    else -> "other"
                }
            """.trimIndent(),
        )
        assertContains(js, "const doubled = Math.imul(x, 2)")
        assertContains(js, "doubled === 4")
    }

    @Test
    fun `Map getValue routes through the loud helper`() {
        // #144: Kotlin Map.getValue throws on a missing key — a silent `.get()` (undefined)
        // or an unmapped method call would both be wrong.
        val js = transpileSource(
            """
            fun f(m: Map<String, Int>): Int {
                return m.getValue("k")
            }
            """.trimIndent(),
        )
        assertContains(js, "ktox_getValue(m, \"k\")")
    }

    @Test
    fun `elvis with return lowers to a null-guard, not the elvis expression`() {
        val js = transpileSource(
            """
            fun f(x: String?): String {
                val y = x ?: return "none"
                return y
            }
            """.trimIndent(),
        )
        assertContains(js, "const y = x;")
        assertContains(js, "if (y == null)")
        assertContains(js, "return \"none\"")
    }

    @Test
    fun `safe-call chain with a jump elvis bound to a local guards, never assigns the jump`() {
        val js = transpileSource(
            """
            fun f(x: String?): Int {
                val y = x?.length ?: return -1
                return y
            }
            """.trimIndent(),
        )
        // JS lowers `x?.length` to a full expression, so the value binds then the jump guards.
        assertContains(js, "if (y == null)")
        assertContains(js, "return -1")
        assertFalse(js.contains("= return"), "a jump elvis must not be assigned as a value:\n$js")
    }

    @Test
    fun `safe-qualified assignment guards the receiver instead of assigning to a ternary`() {
        val js = transpileSource(
            """
            class Box { var value: Int = 0 }
            fun set(b: Box?) {
                b?.value = 5
            }
            """.trimIndent(),
        )
        // `b?.value = 5` is a CONDITIONAL assignment; it must become a null-guarded write, not an
        // assignment to the ternary safe-call READ (`(b != null ? b.value : null) = 5`), which is invalid JS.
        assertContains(js, "if (b != null) b.value = 5")
        assertFalse(js.contains(") = 5"), "must not assign to a ternary safe-call read:\n$js")
    }

    @Test
    fun `value-class dot-value lowers to identity through a bare-name alias local`() {
        // `current` is a bare-name alias of the nullable value-class parameter `item`; its type must be
        // inferred from `item` so `current.value` lowers to identity (the wrapper is erased at runtime),
        // not a literal `current.value` which would be undefined. js.Slot is a @JvmInline value class.
        val js = transpileSource(
            """
            import js.Slot
            fun test(item: Slot?) {
                val current = item
                if (current != null) {
                    val v = current.value
                }
            }
            """.trimIndent(),
        )
        assertContains(js, "const v = current;")
        assertFalse(js.contains("current.value"), "value-class .value must lower to identity:\n$js")
    }

    @Test
    fun `named bitwise infix maps to symbolic JS operators while boolean and-or stay logical`() {
        val js = transpileSource(
            """
            fun band(a: Int, b: Int): Int = a and b
            fun bor(a: Int, b: Int): Int = a or b
            fun bxor(a: Int, b: Int): Int = a xor b
            fun bshl(a: Int): Int = a shl 2
            fun bshr(a: Int): Int = a shr 1
            fun bushr(a: Int): Int = a ushr 1
            fun land(a: Boolean, b: Boolean): Boolean = a and b
            """.trimIndent(),
        )
        assertContains(js, "(a & b)")
        assertContains(js, "(a | b)")
        assertContains(js, "(a ^ b)")
        assertContains(js, "(a << 2)")
        assertContains(js, "(a >> 1)")
        assertContains(js, "(a >>> 1)")
        // Boolean operands fall back to logical && (not bitwise &).
        assertContains(js, "(a && b)")
    }

    @Test
    fun `anonymous function expression transpiles to an arrow with explicit return`() {
        val js = transpileSource(
            """
            external fun onEvent(cb: Function<Unit>)
            external fun doThing(x: Int)
            fun setup() {
                onEvent(fun(a: Int, b: Int) {
                    if (a == 0) return
                    doThing(b)
                })
            }
            """.trimIndent(),
        )
        assertContains(js, "(a, b) =>")
        assertContains(js, "return;")
        assertContains(js, "doThing(b);")
        // An anonymous function does NOT implicitly return its last statement (unlike a lambda).
        assertFalse(js.contains("return doThing"), "anonymous fn must not implicit-return:\n$js")
    }

    @Test
    fun `object with a mutable var is not frozen so the var can be reassigned`() {
        val js = transpileSource(
            """
            object Counter {
                var count = 0
                fun bump() { count = count + 1 }
            }
            """.trimIndent(),
        )
        assertContains(js, "const Counter = {")
        assertFalse(js.contains("Object.freeze"), "an object with a var must not be frozen:\n$js")
    }

    @Test
    fun `object with only vals stays frozen`() {
        val js = transpileSource(
            """
            object Config {
                val name = "x"
            }
            """.trimIndent(),
        )
        assertContains(js, "Object.freeze")
    }

    @Test
    fun `Int divided by Int truncates toward zero`() {
        val js = transpileSource(
            """
            fun test(a: Int, b: Int): Int = a / b
            """.trimIndent(),
        )
        // Through the runtime, which truncates toward zero and throws ArithmeticException on a zero divisor.
        assertContains(js, "ktox_idiv(a, b)")
    }

    @Test
    fun `Double divided by Int stays floating-point division`() {
        val js = transpileSource(
            """
            fun test(a: Double, b: Int): Double = a / b
            """.trimIndent(),
        )
        assertFalse(js.contains("Math.trunc"), "Double / Int must not truncate: $js")
    }
}
