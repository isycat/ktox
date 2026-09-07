package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A call the frontend binds to a TOP-LEVEL function that exists on the classpath only takes the
 * name that function's own descriptor emits under — its `@NativeName`, else its Kotlin name —
 * from every face a bare call has: a class body, an object body, a top-level function, a
 * receiver lambda and a local function. Executed under LuaJ against the lua the library's own
 * source emits, because the wrong overload is valid lua that runs the wrong body.
 *
 * The questkit shape: `fun signal(hook: String, amount: Int = 1)` beside
 * `@NativeName("signal_hook") fun signal(hook: WorldHook, amount: Int = 1)`, both compiled into
 * one facade class. A by-name pick over `Class.getMethods()` handed EVERY call of the name the
 * `@NativeName` of whichever method reflection listed first — `signal_hook` in most JVM launches,
 * `signal` in the rest — so the addon's item, talk and interact objectives progressed in one build
 * and never in the next.
 */
class LuaTopLevelCalleeFacesTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-top-level-callee-faces").toFile()

    private fun transpile(
        source: String,
        fileName: String,
    ): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, fileName).apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun run(
        chunks: List<String>,
        entry: String = "probe",
    ): String {
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load("require = function() end", "stub.lua").call()
        chunks.forEachIndexed { i, chunk -> globals.load(chunk, "@Chunk$i.lua").call() }
        return globals.get(entry).call().tojstring()
    }

    private val librarySource: String
        get() {
            val file = File("src/test/kotlin/overloadlib/OverloadLibrary.kt")
            assertTrue(file.isFile, "the fixture library source must be readable from the module dir: ${file.absolutePath}")
            return file.readText()
        }

    private val consumer =
        """
        import overloadlib.WorldHook
        import overloadlib.signal

        class Caller {
            fun fromClass(): String = signal("c") + "," + signal(WorldHook("c"))
        }

        object Board {
            fun fromObject(): String = signal("o", 2) + "," + signal(WorldHook("o"), 2)
        }

        open class Base

        object Inst : Base() {
            fun fromInstanceLike(): String = signal("i") + "," + signal(WorldHook("i"))
        }

        fun fromTop(): String = signal("t") + "," + signal(WorldHook("t"))

        class Ctx

        fun Ctx.dsl(fn: Ctx.() -> String): String = fn()

        fun fromReceiverLambda(): String = Ctx().dsl { signal("r") + "," + signal(WorldHook("r")) }

        fun fromLocal(): String {
            fun loc(): String = signal("l") + "," + signal(WorldHook("l"))
            return loc()
        }

        fun probe(): String =
            Caller().fromClass() + " " + Board.fromObject() + " " + Inst.fromInstanceLike() + " " + fromTop() + " " +
                fromReceiverLambda() + " " + fromLocal()
        """

    @Test
    fun `every bare face of a classpath top-level overload set calls the overload the frontend bound`() {
        val libraryLua = transpile(librarySource, "OverloadLibrary.kt")
        val consumerLua = transpile(consumer, "Consumer.kt")
        val diagnostics = "library:\n$libraryLua\nconsumer:\n$consumerLua"
        // The descriptor's name on each face, spelled out so a by-name pick fails here — whichever
        // sibling it lands on — rather than only in whichever runtime line runs the wrong body.
        for (tag in listOf("c", "o", "i", "t", "r", "l")) {
            assertContains(consumerLua, "signal(\"$tag\"", message = "the String overload keeps its Kotlin name ($tag):\n$diagnostics")
            assertContains(consumerLua, "signal_hook(WorldHook:new(\"$tag\")", message = "the WorldHook overload takes its @NativeName ($tag):\n$diagnostics")
        }
        assertContains(libraryLua, "function signal(hook, amount)", message = "the library emits the plain form under its Kotlin name:\n$libraryLua")
        assertContains(libraryLua, "function signal_hook(hook, amount)", message = "the library emits the annotated form under its native name:\n$libraryLua")
        val got = runCatching { run(listOf(libraryLua, consumerLua)) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$diagnostics", it) }
        assertEquals(
            "signal:c:1,hook:c:1 signal:o:2,hook:o:2 signal:i:1,hook:i:1 signal:t:1,hook:t:1 signal:r:1,hook:r:1 signal:l:1,hook:l:1",
            got,
            diagnostics,
        )
    }

    /** Two fresh transpilers, one answer: the name comes from the descriptor, not from an enumeration order. */
    @Test
    fun `a classpath top-level callee transpiles identically in fresh transpiler instances`() {
        val first = transpile(consumer, "Consumer.kt")
        val second = transpile(consumer, "Consumer.kt")
        assertEquals(first, second, "the consumer's emission must not depend on the transpiler instance")
        assertContains(first, "signal(\"t\"", message = first)
        assertContains(first, "signal_hook(WorldHook:new(\"t\")", message = first)
    }

    /**
     * The same trio declared in SOURCE beside the consumer: the declaration emits under the
     * descriptor's names and every face calls them, exactly as the classpath consumer does.
     */
    @Test
    fun `every bare face of a source top-level overload set calls the overload the frontend bound`() {
        val lua =
            transpile(
                """
                import com.isycat.ktox.annotations.NativeName

                class Hook(val tag: String)

                fun signal(hook: String, amount: Int = 1): String = "signal:" + hook + ":" + amount

                @NativeName("signal_hook")
                fun signal(hook: Hook, amount: Int = 1): String = "hook:" + hook.tag + ":" + amount

                class Caller {
                    fun fromClass(): String = signal("c") + "," + signal(Hook("c"))
                }

                object Board {
                    fun fromObject(): String = signal("o", 2) + "," + signal(Hook("o"), 2)
                }

                fun fromTop(): String = signal("t") + "," + signal(Hook("t"))

                class Ctx

                fun Ctx.dsl(fn: Ctx.() -> String): String = fn()

                fun fromReceiverLambda(): String = Ctx().dsl { signal("r") + "," + signal(Hook("r")) }

                fun fromLocal(): String {
                    fun loc(): String = signal("l") + "," + signal(Hook("l"))
                    return loc()
                }

                fun probe(): String = Caller().fromClass() + " " + Board.fromObject() + " " + fromTop() + " " + fromReceiverLambda() + " " + fromLocal()
                """,
                "Test.kt",
            )
        val got = runCatching { run(listOf(lua)) }.getOrElse { throw AssertionError("lua raised ${it.message}:\n$lua", it) }
        assertEquals("signal:c:1,hook:c:1 signal:o:2,hook:o:2 signal:t:1,hook:t:1 signal:r:1,hook:r:1 signal:l:1,hook:l:1", got, lua)
    }
}
