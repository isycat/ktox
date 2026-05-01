package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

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
                    return -x;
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
                    i--;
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

            function foo() {
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `elvis operator maps to nullish coalescing`() {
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
                return x ?? "default";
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
        assertContains(js, "42")
        assertContains(js, "100")
        assertContains(js, "255")
        assertFalse(js.contains("42u"), "unsigned suffix must be stripped in JS")
        assertFalse(js.contains("100uL"), "unsigned long suffix must be stripped in JS")
        assertFalse(js.contains("255U"), "uppercase unsigned suffix must be stripped in JS")
    }
}
