package com.isycat.ktox.lua

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A PRIVATE member of an unrelated class must not claim a stdlib property name outside its own
 * class: a `private val values` in one class disqualified every `map.values` in the source set
 * from the stdlib lowering (the receiver's inferred type is unresolvable, the pick fell back to
 * first-by-name), and the read emitted a raw `.values` field index — nil at runtime. Kotlin
 * itself can never resolve such an access to another class's private member.
 */
class PrivateMemberClaimTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-private-claim").toFile()

    @Test
    fun `private member of an unrelated class does not claim a stdlib property`() {
        val transpiler = KotlinToLuaTranspiler()
        try {
            val store =
                File(tempDir, "Store.kt").apply {
                    writeText(
                        """
                        class Store {
                            private val values = mutableMapOf<String, Int>()

                            fun bump(key: String) {
                                values[key] = (values[key] ?: 0) + 1
                            }
                        }
                        """.trimIndent(),
                    )
                }
            val engine =
                File(tempDir, "Engine.kt").apply {
                    writeText(
                        """
                        class Engine {
                            private val defs = mutableMapOf<String, Int>()

                            fun anyPositive(): Boolean = defs.values.any { it > 0 }
                        }
                        """.trimIndent(),
                    )
                }
            val lua = transpiler.transpile(engine, allSourceFiles = listOf(store, engine))
            assertTrue(
                lua.contains("ktox_values("),
                "map.values must lower to ktox_values despite an unrelated private 'values'; got:\n$lua",
            )
        } finally {
            transpiler.close()
        }
    }
}
