package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A SOURCE class whose accessors carry @get:/@set:NativeName, EXECUTED under zig c++. The use sites called
 * `h->GetHp()` and `h->SetHp(v)` (core resolves them from the annotation) while the class defined neither: a compile
 * error. The property keeps its backing field and the class defines the accessors under the annotated names, a
 * bodied getter under its.
 */
@RunWith(CppProbeBatch::class)
class CppNativeAccessorNamesTest {
    @Test
    fun `annotated accessors execute`() {
        CppExecutionHarness.assertProbe(
            """
            import com.isycat.ktox.annotations.NativeName

            class Hero {
                @get:NativeName("GetHp")
                @set:NativeName("SetHp")
                var hp: Int = 10

                @get:NativeName("GetName")
                val name: String
                    get() = "hero"

                @get:NativeName("GetLabel")
                @set:NativeName("SetLabel")
                var label: String = "x"
                    set(value) {
                        field = value + "!"
                    }
            }

            fun probe(): String {
                val h = Hero()
                h.hp += 5
                h.hp = h.hp * 2
                h.label = "y"
                return "" + h.hp + "|" + h.name + "|" + h.label
            }
            """,
            "30|hero|y!",
        )
    }

    @Test
    fun `annotated accessors are defined under their names`() {
        val dir = java.nio.file.Files.createTempDirectory("ktox-cpp-native-accessors").toFile()
        val kt = java.io.File(dir, "Test.kt").apply { writeText("""
                import com.isycat.ktox.annotations.NativeName

                class Hero {
                    @get:NativeName("GetHp")
                    @set:NativeName("SetHp")
                    var hp: Int = 10

                    @get:NativeName("GetName")
                    val name: String
                        get() = "hero"

                    @get:NativeName("GetLabel")
                    @set:NativeName("SetLabel")
                    var label: String = "x"
                        set(value) {
                            field = value + "!"
                        }
                }

                fun probe(): String {
                    val h = Hero()
                    h.hp += 5
                    h.hp = h.hp * 2
                    h.label = "y"
                    return "" + h.hp + "|" + h.name + "|" + h.label
                }
""".trimIndent()) }
        val out = KotlinToCppTranspiler().use { it.transpile(kt, allSourceFiles = listOf(kt)) }
        kotlin.test.assertTrue(out.contains("GetHp() const") && out.contains("void SetHp(int32_t value)") && out.contains("GetName() const") && out.contains("void SetLabel(std::string value)"), "the class must define the annotated accessors:" + System.lineSeparator() + out)
    }

    @Test
    fun `an object's annotated accessors execute`() {
        CppExecutionHarness.assertProbe(
            """
            import com.isycat.ktox.annotations.NativeName

            object Config {
                @get:NativeName("GetHp")
                @set:NativeName("SetHp")
                var hp: Int = 10

                @get:NativeName("GetName")
                val name: String
                    get() = "hero"

                @get:NativeName("GetLabel")
                @set:NativeName("SetLabel")
                var label: String = "x"
                    set(value) {
                        field = value + "!"
                    }
            }

            fun probe(): String {
                Config.hp += 5
                Config.hp = Config.hp * 2
                Config.label = "y"
                return "" + Config.hp + "|" + Config.name + "|" + Config.label
            }
            """,
            "30|hero|y!",
        )
    }
}
