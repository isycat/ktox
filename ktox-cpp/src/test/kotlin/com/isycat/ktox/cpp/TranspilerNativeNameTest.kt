package com.isycat.ktox.cpp

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class TranspilerNativeNameTest {
    private lateinit var transpiler: KotlinToCppTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToCppTranspiler()
        tempDir = Files.createTempDirectory("ktox-cpp-native-name-test").toFile()
    }

    @After
    fun tearDown() {
        transpiler.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `import from dependency with NativeName uses native name`() {
        val dependencyFile = File(tempDir, "Base.kt").apply {
            writeText(
                """
                package cpp
                import com.isycat.ktox.annotations.NativeName
                class Base {
                    @get:NativeName("GetHealth")
                    @set:NativeName("SetHealth")
                    var health: Int = 100
                }
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import cpp.Base
                import com.isycat.ktox.annotations.NativeName
                import com.isycat.ktox.annotations.TranspileBehavior
                
                @NativeName("PoTayToeHaver", TranspileBehavior.NORMAL)
                class PotatoHaver {
                    @NativeName("poTayToe")
                    var potato: String = "potato"
                }
                
                fun test(b: Base, p: PotatoHaver) {
                    val h = b.health
                    b.health = 200
                    val x = p.potato
                    p.potato = "poTayToe"
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertFalse { cpp.contains("""/PotatoHaver.hpp"""") }

        assertContains(
            cpp,
            """
            #include "ktox-lib.hpp"

            #include "cpp/Base.hpp"

            class PoTayToeHaver {
            public:
                std::string poTayToe = "potato";
            """.trimIndent()
        )

        assertContains(
            cpp,
            """
            auto test(std::shared_ptr<Base> b, PoTayToeHaver p) {
                const auto h = b->GetHealth();
                b->SetHealth(200);
                const std::string x = p.poTayToe;
                p.poTayToe = "poTayToe";
            }
            """.trimIndent()
        )
    }

    @Test
    fun `NativeName on function call from dependency uses native name`() {
        val dependencyFile = File(tempDir, "HeroLib.kt").apply {
            writeText(
                """
                package game
                import com.isycat.ktox.annotations.NativeName
                interface CScriptHeroList {
                    @NativeName("GetHero")
                    fun getHero(nth: Int): String?
                }
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun useHeroList(heroList: CScriptHeroList) {
                    val hero = heroList.getHero(0)
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertContains(
            cpp,
            """
            auto useHeroList(std::shared_ptr<CScriptHeroList> heroList) {
                const auto hero = heroList->GetHero(0);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("heroList.getHero(0)"))
    }

    @Test
    fun `NativeName on function call via imported top-level val uses native name`() {
        val dependencyFile = File(tempDir, "HeroLib.kt").apply {
            writeText(
                """
                package game
                import com.isycat.ktox.annotations.NativeName
                interface CScriptHeroList {
                    @NativeName("GetHero")
                    fun getHero(nth: Int): String?
                }
                val HeroList: CScriptHeroList = TODO()
                """.trimIndent()
            )
        }

        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.HeroList
                fun main() {
                    val hero = HeroList.getHero(0)
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile, dependencyFile)
        )

        assertContains(
            cpp,
            """
            auto main() {
                const auto hero = HeroList->GetHero(0);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("HeroList.getHero(0)"))
    }

    @Test
    fun `NativeName on classpath dependency class property uses native name`() {
        // cpp.Base is a compiled class on the test classpath (not a source file).
        // This test verifies that @get:NativeName / @set:NativeName are resolved via
        // classpath reflection rather than PSI, matching real Gradle dependency usage.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import cpp.Base
                
                fun test(b: Base) {
                    val h = b.health
                    b.health = 200
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(
            cpp,
            """
            auto test(Base b) {
                const auto h = b.GetHealth();
                b.SetHealth(200);
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("b.health"))
    }

    @Test
    fun `NativeName on classpath dependency interface method uses native name`() {
        // game.CScriptHeroList is a compiled interface on the test classpath (not a source file).
        // This test verifies that @NativeName on interface methods is resolved via
        // classpath reflection rather than PSI, matching real Gradle dependency usage.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                fun useHeroList(heroList: CScriptHeroList) {
                    val hero = heroList.getHero(0)
                    val p1 = hero.potato
                    val p2 = hero.potato2
                    hero.potato2 = "potato2"
                    val p3 = hero.potato3
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(
            cpp,
            """
            #include "game/CScriptHeroList.hpp"

            auto useHeroList(CScriptHeroList heroList) {
                const auto hero = heroList.GetHero(0);
                const std::string p1 = hero.GetPotato();
                const std::string p2 = hero.GetPotato2();
                hero.SetPotato2("potato2");
                const std::string p3 = hero.potato3;
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("heroList.getHero(0)"))
    }

    @Test
    fun `NativeName on classpath dependency interface itself uses native name`() {
        // food.Potato is a compiled interface on the test classpath (not a source file).
        // This test verifies that a class-level @NativeName("PoTayToe") on an interface
        // is resolved via classpath reflection and applied to type references such as
        // function parameter types.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import food.Potato
                fun usePotato(p: Potato) {
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(
            cpp,
            """
            auto usePotato(PoTayToe p) {
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Potato p"))
    }

    @Test
    fun `NativeName on classpath dependency class itself uses native name`() {
        // food.PotatoVendor is a compiled class on the test classpath (not a source file).
        // This test verifies that a class-level @NativeName("PoTayToeVendor") on a class
        // is resolved via classpath reflection and applied to type references such as
        // function parameter types.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import food.PotatoVendor
                fun useVendor(v: PotatoVendor) {
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(
            cpp,
            """
            auto useVendor(PoTayToeVendor v) {
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("PotatoVendor v"))
    }

    @Test
    fun `NativeName NORMAL on classpath dependency class uses native name for type references`() {
        // food.Baker is a compiled class on the test classpath with
        // @NativeName("CookMaster", TranspileBehavior.NORMAL).
        // This verifies the reflection-based native-name reader correctly reads
        // `value` when the compiled annotation also has a non-default `transpileBehavior`
        // field — i.e. the "across JARs" path works for TranspileBehavior.NORMAL.
        val sourceFile = File(tempDir, "Main.kt").apply {
            writeText(
                """
                import food.Baker
                fun useBaker(b: Baker) {
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(
            sourceFile,
            allSourceFiles = listOf(sourceFile),
        )

        assertContains(
            cpp,
            """
            auto useBaker(CookMaster b) {
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("Baker b"), "Original Kotlin class name must not appear in output")
    }

    @Test
    fun `NativeName compound plusAssign on classpath property uses getter and setter`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import cpp.Base
                fun test(b: Base) {
                    b.health += 25
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            auto test(Base b) {
                b.SetHealth(ktox::add32(b.GetHealth(), 25));
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("b.health"), "Should not access health field directly")
    }

    @Test
    fun `NativeName compound minusAssign on classpath property uses getter and setter`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import cpp.Base
                fun test(b: Base) {
                    b.health -= 5
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            auto test(Base b) {
                b.SetHealth(ktox::sub32(b.GetHealth(), 5));
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `NativeName on classpath property inside lambda with typed param uses native name`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import cpp.Base
                fun test(items: List<Base>) {
                    items.forEach { b: Base ->
                        val h = b.health
                    }
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            auto test(ktox::List<Base> items) {
                ktox::forEach(items, [&](Base b) {
                const auto h = b.GetHealth();
            });
            }
            """.trimIndent(),
        )
        assertFalse(cpp.contains("b.health"), "Should not access health field directly in lambda")
    }

    @Test
    fun `get and set NativeName on constructor param uses getter and setter calls in C++`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import com.isycat.ktox.annotations.NativeName

                open class Panel(
                    @get:NativeName("BAcceptsFocus")
                    @set:NativeName("SetAcceptsFocus")
                    open var acceptsfocus: Boolean? = null,
                )

                class GoodDayHud : Panel() {
                    fun onLoad() {
                        acceptsfocus = true
                        val focusval = acceptsfocus
                    }
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            class GoodDayHud : public Panel {
            public:

                GoodDayHud() : Panel(std::nullopt) {}

                auto onLoad() {
                    this->SetAcceptsFocus(true);
                    const auto focusval = this->BAcceptsFocus();
                }

                std::string toString() override { return "GoodDayHud"; }

            };
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `get and set NativeName on body property uses getter and setter calls in C++`() {
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import com.isycat.ktox.annotations.NativeName

                class Entity {
                    @get:NativeName("GetHealth")
                    @set:NativeName("SetHealth")
                    var health: Int = 100

                    fun useHealth() {
                        health = 200
                        val h = health
                    }
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            class Entity : public ktox::KtObject {
            public:
                int32_t health = 100;

                int32_t GetHealth() const {
                    return health;
                }

                void SetHealth(int32_t value) {
                    health = value;
                }

                auto useHealth() {
                    this->SetHealth(200);
                    const auto h = this->GetHealth();
                }

                std::string toString() override { return "Entity"; }

            };
            """.trimIndent().trim(),
        )
    }

    @Test
    fun `plain constructor parameter is NOT confused with a same-named getter on an imported class`() {
        // Regression: `val hero: CScriptHeroList` (plain property, no @NativeName) was being
        // incorrectly treated as `GetHero()` because the last-resort import scan matched the
        // `getHero()` method on the imported CScriptHeroList class.  The bare name `hero` must
        // remain a plain field access, not `this->GetHero()`.
        val sourceFile = File(tempDir, "Test.kt").apply {
            writeText(
                """
                import game.CScriptHeroList
                class HeroStats(val hero: CScriptHeroList) {
                    fun getPotato(): String {
                        return hero.potato
                    }
                }
                """.trimIndent()
            )
        }

        val cpp = transpiler.transpile(sourceFile, allSourceFiles = listOf(sourceFile))

        assertContains(
            cpp,
            """
            class HeroStats : public ktox::KtObject {
            public:
                CScriptHeroList hero;

                HeroStats(CScriptHeroList hero) : hero(hero) {}

                std::string getPotato() {
                    return hero.GetPotato();
                }

                std::string toString() override { return "HeroStats"; }

            };
            """.trimIndent().trim(),
        )
    }
}
