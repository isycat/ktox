package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

class PotatoDebugTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-potato").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `debug potato class`() {
        val source = """
            import com.isycat.ktox.annotations.NativeName

            class Potato {
                @set:NativeName("SetName")
                @get:NativeName("GetName")
                var name: String = "Potato"

                val x: Int get() = 42
                var y: Int
                    get() {
                        return 25
                    }
                    set(value) {
                        println("heyyy")
                    }
            }

            fun main() {
                val p = Potato:new()
                println(p.x)
                p.y = 23
            }
        """.trimIndent()
        val file = File(tempDir, "Main.kt").apply { writeText(source) }
        val lua = transpiler.transpile(file, allSourceFiles = listOf(file))
        println("=== ACTUAL LUA OUTPUT ===")
        println(lua)
        println("=== END ===")
    }
}
