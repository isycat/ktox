package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** Scratch probe for the pocket2 UnitUtil.getStats NOTHING-resolution. DELETE after use. */
class SmartCastMemberProbeTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-smartcast-probe").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun probe() {
        val file =
            File(tempDir, "Test.kt").apply {
                writeText(
                    """
                    import com.example.missing.NoSuchThing

                    class StatsImpl : BaseNPC {
                        override val unitName: String get() = "x"
                        override val isAlive: Boolean get() = true
                        override var health: Int = 1
                        override val isNull: Boolean get() = false
                        override fun removeSelf() {}

                        fun getStats(forceUpdate: Boolean = false): Int = if (forceUpdate) 2 else 1
                    }

                    object UnitUtil {
                        fun getStats(unit: BaseNPC, forceUpdate: Boolean = false): Int? {
                            val mod = findMod(unit)
                            if (mod is StatsImpl) {
                                return mod.getStats(forceUpdate)
                            }
                            return null
                        }
                    }

                    external fun findMod(unit: BaseNPC): BaseNPC?
                    """.trimIndent(),
                )
            }
        println("==== PROBE OUTPUT ====")
        println(transpiler.transpile(file, allSourceFiles = listOf(file)))
        println("==== END PROBE ====")
    }
}
