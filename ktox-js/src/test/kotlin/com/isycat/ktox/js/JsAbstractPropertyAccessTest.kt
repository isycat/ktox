package com.isycat.ktox.js

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An ABSTRACT property reads the same through the supertype whichever way the implementor backs it.
 *
 * EXECUTED, because the wrong answer was an undefined and nothing else: a read typed as the
 * interface emitted a FIELD access, which a computed implementor does not have, so every
 * getter-backed class answered undefined at every interface-typed use site.
 */
class JsAbstractPropertyAccessTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-abstract-property").toFile()

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        val js =
            try {
                val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
                transpiler.transpile(file, allSourceFiles = listOf(file))
            } finally {
                transpiler.close()
            }
        val lib = KtoxJsRuntime.all
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val result = V8TestEngine.run(script)
        assertEquals(0, result.exitCode, "expected $expected:\n${result.output}")
    }

    @Test
    fun `a field backed implementor reads through the interface`() {
        assertProbe(
            """
                interface HasName {
                    val name: String
                }

                class FieldBacked(override val name: String) : HasName

                fun readIt(x: HasName): String = x.name

                fun probe(): String = readIt(FieldBacked("field"))
            """,
            "field",
        )
    }

    @Test
    fun `a getter backed implementor reads through the interface`() {
        assertProbe(
            """
                interface HasName {
                    val name: String
                }

                class GetterBacked(private val n: String) : HasName {
                    override val name: String get() = n
                }

                fun readIt(x: HasName): String = x.name

                fun probe(): String = readIt(GetterBacked("getter"))
            """,
            "getter",
        )
    }

    @Test
    fun `both backings answer the same read site`() {
        assertProbe(
            """
                interface HasName {
                    val name: String
                }

                class FieldBacked(override val name: String) : HasName

                class GetterBacked(private val n: String) : HasName {
                    override val name: String get() = n
                }

                fun readIt(x: HasName): String = x.name

                fun probe(): String {
                    val all = listOf(FieldBacked("a"), GetterBacked("b"))
                    return all.joinToString("/") { readIt(it) }
                }
            """,
            "a/b",
        )
    }

    @Test
    fun `an abstract class property reads through the base type`() {
        assertProbe(
            """
                abstract class Named {
                    abstract val name: String
                }

                class FieldBacked(override val name: String) : Named()

                class GetterBacked(private val n: String) : Named() {
                    override val name: String get() = n
                }

                fun readIt(x: Named): String = x.name

                fun probe(): String = readIt(FieldBacked("f")) + "/" + readIt(GetterBacked("g"))
            """,
            "f/g",
        )
    }

    @Test
    fun `a var abstract property writes through the interface`() {
        assertProbe(
            """
                interface Counter {
                    var hits: Int
                }

                class FieldBacked(override var hits: Int) : Counter

                fun bump(c: Counter): Int {
                    c.hits = c.hits + 1
                    return c.hits
                }

                fun probe(): String = bump(FieldBacked(1)).toString()
            """,
            "2",
        )
    }
}
