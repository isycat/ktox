package com.isycat.ktox.cpp

import kotlin.test.Test
import org.junit.runner.RunWith

/**
 * A property's storage under its accessors, EXECUTED under zig c++. `var x = 1; set(value) { field = value * 2 }`
 * stored `x` as a plain field and rendered the setter's `field` as a hidden `__x_field` the class never declared (a
 * compile error), and `var y = "a"; get() = field + "?"` declared its hidden slot WITHOUT the initializer, so the
 * first read answered "?" (silent). `field` names the storage the class declared; a hidden slot keeps the initializer.
 */
@RunWith(CppProbeBatch::class)
class CppPropertyStorageTest {
    @Test
    fun `accessors write and read the storage the class declares`() {
        CppExecutionHarness.assertProbe(
            """
            class B {
                var x: Int = 1
                    set(value) {
                        field = value * 2
                    }
                var y: String = "a"
                    get() = field + "?"
                    set(value) {
                        field = value + "!"
                    }
                val z: Int = 7
                    get() = field + 1
            }

            fun probe(): String {
                val b = B()
                val first = "" + b.x + "|" + b.y + "|" + b.z
                b.x = 5
                b.y = "q"
                return first + "|" + b.x + "|" + b.y
            }
            """,
            "1|a?|8|10|q!?",
        )
    }

    @Test
    fun `an object's accessors write and read the storage it declares`() {
        CppExecutionHarness.assertProbe(
            """
            object Cfg {
                var x: Int = 1
                    set(value) {
                        field = value * 2
                    }
                var y: String = "a"
                    get() = field + "?"
                    set(value) {
                        field = value + "!"
                    }
                val z: Int = 7
                    get() = field + 1
            }

            fun probe(): String {
                val first = "" + Cfg.x + "|" + Cfg.y + "|" + Cfg.z
                Cfg.x = 5
                Cfg.y = "q"
                return first + "|" + Cfg.x + "|" + Cfg.y
            }
            """,
            "1|a?|8|10|q!?",
        )
    }

    @Test
    fun `a companion's accessors write and read the storage it declares`() {
        CppExecutionHarness.assertProbe(
            """
            class Host {
                companion object {
                    var x: Int = 1
                        set(value) {
                            field = value * 2
                        }
                    var y: String = "a"
                        get() = field + "?"
                        set(value) {
                            field = value + "!"
                        }
                    val z: Int = 7
                        get() = field + 1
                }
            }

            fun probe(): String {
                val first = "" + Host.x + "|" + Host.y + "|" + Host.z
                Host.x = 5
                Host.y = "q"
                return first + "|" + Host.x + "|" + Host.y
            }
            """,
            "1|a?|8|10|q!?",
        )
    }
}
