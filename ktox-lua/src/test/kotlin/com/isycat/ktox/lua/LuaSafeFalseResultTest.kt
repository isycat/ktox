package com.isycat.ktox.lua

import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A safe call whose value is `false`, EXECUTED under LuaJ: it answers false, not null.
 *
 * Lua guards a safe call as `x ~= nil and value or nil`, and that idiom turns a `false` value into nil. The false-
 * preserving form was used only for calls core had typed Boolean, and several paths never looked: a Boolean property
 * read through a chain, a function value's `?.invoke()`, a function value with a receiver, an `operator fun invoke`
 * behind `?.`. A value typed `Any` or a type parameter can be false as well. Each of these answered null, silently,
 * so `h?.flags?.on == false` was false for a flag that is false.
 *
 * Each expected value is what the same Kotlin answers in this JVM. Each shape is its own case.
 */
class LuaSafeFalseResultTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-safe-false-result").toFile()

    private fun runProbe(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        val lua =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val globals = JsePlatform.standardGlobals()
        globals.load(checkNotNull(javaClass.getResource("/ktox-lib.lua")).readText(), "ktox-lib.lua").call()
        return runCatching {
            val chunk = lua.lineSequence().filterNot { it.startsWith("require(") }.joinToString(System.lineSeparator())
            globals.load(chunk, "Test.lua").call()
            globals.get("probe").call().tojstring()
        }.getOrElse { "!! ${it.message} // $lua" }
    }

    private class Flags(
        val on: Boolean,
    ) {
        fun isOn(): Boolean = on
    }

    private class Holder(
        val flags: Flags?,
    )

    private fun makeHolder(): Holder? = Holder(Flags(false))

    @Test
    fun `a Boolean property read through a safe chain`() {
        val h = makeHolder()
        assertEquals(
            "" + h?.flags?.on + "," + (h?.flags?.on == false) + "," + h?.flags?.isOn(),
            runProbe(
                """
                class Flags(val on: Boolean) {
                    fun isOn(): Boolean = on
                }

                class Holder(val flags: Flags?)

                fun makeHolder(): Holder? = Holder(Flags(false))

                fun probe(): String {
                    val h = makeHolder()
                    return "" + h?.flags?.on + "," + (h?.flags?.on == false) + "," + h?.flags?.isOn()
                }
                """,
            ),
        )
    }

    private fun makeFn(): (() -> Boolean)? = { false }

    @Test
    fun `a function value invoked through a safe call`() {
        val f = makeFn()
        val g: Int.() -> Boolean = { this > 5 }
        val n: Int? = 3
        assertEquals(
            "" + f?.invoke() + "," + n?.g(),
            runProbe(
                """
                fun makeFn(): (() -> Boolean)? = { false }

                fun probe(): String {
                    val f = makeFn()
                    val g: Int.() -> Boolean = { this > 5 }
                    val n: Int? = 3
                    return "" + f?.invoke() + "," + n?.g()
                }
                """,
            ),
        )
    }

    private class Pred {
        operator fun invoke(): Boolean = false
    }

    private class Box(
        val pred: Pred,
    )

    private fun makeBox(): Box? = Box(Pred())

    @Test
    fun `an operator invoke through a safe call`() {
        val b = makeBox()
        assertEquals(
            "" + b?.pred?.invoke() + "," + b?.pred(),
            runProbe(
                """
                class Pred {
                    operator fun invoke(): Boolean = false
                }

                class Box(val pred: Pred)

                fun makeBox(): Box? = Box(Pred())

                fun probe(): String {
                    val b = makeBox()
                    return "" + b?.pred?.invoke() + "," + b?.pred()
                }
                """,
            ),
        )
    }

    private class Cell<T>(
        val value: T,
    )

    private class Shelf<T>(
        val cell: Cell<T>?,
    )

    private fun <T> read(s: Shelf<T>?): T? = s?.cell?.value

    @Test
    fun `a value typed by a type parameter through a safe chain`() {
        assertEquals(
            "" + read(Shelf(Cell(false))) + "," + (read(Shelf(Cell(false))) == false),
            runProbe(
                """
                class Cell<T>(val value: T)

                class Shelf<T>(val cell: Cell<T>?)

                fun <T> read(s: Shelf<T>?): T? = s?.cell?.value

                fun probe(): String = "" + read(Shelf(Cell(false))) + "," + (read(Shelf(Cell(false))) == false)
                """,
            ),
        )
    }

    private class AnyBox(
        val v: Any,
    )

    private class AnyShelf(
        val box: AnyBox?,
    )

    private fun makeShelf(): AnyShelf? = AnyShelf(AnyBox(false))

    @Test
    fun `a value typed Any through a safe chain`() {
        val a = makeShelf()
        assertEquals(
            "" + a?.box?.v + "," + (a?.box?.v == false),
            runProbe(
                """
                class AnyBox(val v: Any)

                class AnyShelf(val box: AnyBox?)

                fun makeShelf(): AnyShelf? = AnyShelf(AnyBox(false))

                fun probe(): String {
                    val a = makeShelf()
                    return "" + a?.box?.v + "," + (a?.box?.v == false)
                }
                """,
            ),
        )
    }
}
