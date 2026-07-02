package com.isycat.ktox.lua

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * A plain data-class property has no `@NativeName` and no accessor body, so accessing it must emit a
 * FIELD read/write — the transpiler must NOT infer a getter/setter method name, and must NEVER borrow a
 * same-named `@NativeName` accessor from an UNRELATED type.
 */
class DataClassFieldAccessTest {
    private lateinit var transpiler: KotlinToLuaTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToLuaTranspiler()
        tempDir = Files.createTempDirectory("ktox-lua-dataclass-test").toFile()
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

    /** Transpiles [mainName]/[mainSource] with [others] (name to source) also present in the source set. */
    private fun transpileMultiFile(
        mainName: String,
        mainSource: String,
        others: Map<String, String>,
    ): String {
        val otherFiles = others.map { (n, s) -> File(tempDir, n).apply { writeText(s) } }
        val mainFile = File(tempDir, mainName).apply { writeText(mainSource) }
        return transpiler.transpile(mainFile, allSourceFiles = otherFiles + mainFile)
    }

    @Test
    fun `plain data class field access is a field, not a borrowed @NativeName getter`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                interface Entity {
                    @get:NativeName("GetUnitName")
                    val unitName: String
                }

                data class Spec(val unitName: String)

                fun useSpec(spec: Spec): String {
                    return spec.unitName
                }
                """.trimIndent(),
            )
        // Spec.unitName is a plain data-class field — a field read, NOT a borrowed getter call.
        assertContains(lua, "return spec.unitName")
        assertFalse(
            lua.contains("spec:GetUnitName"),
            "Spec.unitName must stay a field, not infer the unrelated Entity.GetUnitName():\n$lua",
        )
    }

    @Test
    fun `data class field access on a typed local is a field`() {
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                interface Entity {
                    @get:NativeName("GetUnitName")
                    val unitName: String
                }

                data class Spec(val unitName: String)

                fun pick(): Spec {
                    val spec: Spec = Spec("x")
                    return spec
                }

                fun name(spec: Spec): String {
                    val s = spec
                    return s.unitName
                }
                """.trimIndent(),
            )
        assertContains(lua, "return s.unitName")
        assertFalse(lua.contains("s:GetUnitName"), "typed-local data-class field must stay a field:\n$lua")
    }

    @Test
    fun `data class field access on a local inferred from a list index is a field`() {
        // Mirrors the real failure: `val spec = roster[i]` where roster is List<Spec>. The local's type
        // is inferred from a list-index expression, not an explicit annotation — the field must still stay
        // a field and not borrow the unrelated Entity.GetUnitName().
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                interface Entity {
                    @get:NativeName("GetUnitName")
                    val unitName: String
                }

                data class Spec(val unitName: String)

                val roster = listOf(Spec("a"), Spec("b"))

                fun pickName(i: Int): String {
                    val spec = roster[i]
                    return spec.unitName
                }
                """.trimIndent(),
            )
        assertContains(lua, "spec.unitName")
        assertFalse(
            lua.contains("spec:GetUnitName"),
            "list-index-inferred data-class field must stay a field:\n$lua",
        )
    }

    @Test
    fun `data class field in a different package is a field (cross-file)`() {
        // The exact shape of the real ktox-dota-example failure: BossSpec lives in its own file/package,
        // referenced both as an explicit typed lambda param and via a member-list index.
        val lua =
            transpileMultiFile(
                "WaveController.kt",
                """
                package com.isycat.dotaaddon

                import com.isycat.dotaaddon.model.BossSpec

                object WaveController {
                    private val bossRoster = listOf(BossSpec("npc_a", "A"), BossSpec("npc_b", "B"))

                    fun spawnBoss(i: Int): String {
                        val spec = bossRoster[i]
                        return spec.unitName
                    }

                    fun precache() {
                        bossRoster.forEach { spec: BossSpec -> use(spec.unitName) }
                    }

                    fun use(name: String) {}
                }
                """.trimIndent(),
                mapOf(
                    "BossSpec.kt" to
                        """
                        package com.isycat.dotaaddon.model

                        data class BossSpec(val unitName: String, val displayName: String)
                        """.trimIndent(),
                ),
            )
        assertFalse(
            lua.contains("spec:GetUnitName"),
            "cross-package data-class field must stay a field, not borrow a native accessor:\n$lua",
        )
        assertContains(lua, "spec.unitName")
    }

    @Test
    fun `a classpath @NativeName accessor never attaches to a same-named source data-class field`() {
        // BaseNPC is a COMPILED classpath fixture with `val unitName @get:NativeName("GetUnitName")` — the
        // exact real-world collision (a jar type like dota's BaseNPC). A plain source `data class Spec(val
        // unitName)` shares the name. The classpath receiver MUST get the accessor; the source data-class
        // field MUST stay a field. Borrowing GetUnitName for Spec is the mistake that must be impossible.
        val lua =
            transpileSource(
                """
                data class Spec(val unitName: String)

                fun onNpc(n: BaseNPC): String = n.unitName
                fun onSpec(s: Spec): String = s.unitName
                """.trimIndent(),
            )
        assertContains(lua, "n:GetUnitName()") // classpath receiver → the @NativeName accessor
        assertContains(lua, "s.unitName") // source data-class receiver → a plain field
        assertFalse(
            lua.contains("s:GetUnitName"),
            "a source data-class field must NEVER borrow BaseNPC's GetUnitName:\n$lua",
        )
    }

    @Test
    fun `a classpath @NativeName method never attaches to a same-named source method`() {
        // The call analog of the field case: AbilityFixture (classpath) has
        // `@NativeName("GetSpecialValueFor") fun getSpecialValueFor(name)`. A source class with a plain
        // same-named method must be called by its plain name — never borrow the unrelated classpath accessor.
        val lua =
            transpileSource(
                """
                class Spec {
                    fun getSpecialValueFor(n: String): Float = 0f
                }

                fun onFx(a: AbilityFixture): Float = a.getSpecialValueFor("x")
                fun onSpec(s: Spec): Float = s.getSpecialValueFor("x")
                """.trimIndent(),
            )
        assertContains(lua, "a:GetSpecialValueFor(") // classpath receiver → the @NativeName method
        assertFalse(
            lua.contains("s:GetSpecialValueFor"),
            "a source method must never borrow an unrelated classpath @NativeName:\n$lua",
        )
    }

    @Test
    fun `implicit it over a listOf data-class val is a field`() {
        // `roster.forEach { it.unitName }` where `roster = listOf(Spec(...))`: implicit `it` is typed as the
        // list element (Spec), so `it.unitName` is the data-class field — not a borrowed native accessor.
        val lua =
            transpileSource(
                """
                import com.isycat.ktox.annotations.NativeName

                interface Entity {
                    @get:NativeName("GetUnitName")
                    val unitName: String
                }

                data class Spec(val unitName: String)

                val roster = listOf(Spec("a"), Spec("b"))

                fun names() {
                    roster.forEach { use(it.unitName) }
                }

                fun use(s: String) {}
                """.trimIndent(),
            )
        assertContains(lua, "it.unitName")
        assertFalse(lua.contains("it:GetUnitName"), "implicit-it data-class field must stay a field:\n$lua")
    }
}
