package com.isycat.ktox.js

import org.junit.After
import org.junit.Before
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * Set membership (`in` / `!in` / `.contains`) and List sort lowering. A JS `Set` has `.has()` but NOT
 * `.includes()` (which would return `undefined` — making `!in` always true), and Kotlin's non-mutating
 * sort functions have no same-named JS array method.
 */
class JsCollectionOpsTest {
    private lateinit var transpiler: KotlinToJsTranspiler
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        transpiler = KotlinToJsTranspiler()
        tempDir = Files.createTempDirectory("ktox-js-test").toFile()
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

    // --- Set membership → .has() ------------------------------------------------

    @Test
    fun `in on a setOf literal emits has, not includes`() {
        val js = transpileSource("fun f(x: Int) = x in setOf(1, 2, 3)")
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "Set membership must use .has():\n$js")
    }

    @Test
    fun `not-in on a Set-typed local emits negated has`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val s = setOf(1, 2, 3)
                    return x !in s
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "!in on a Set must be !set.has():\n$js")
    }

    @Test
    fun `in on a toSet() local emits has`() {
        // The exact shape that first surfaced the bug: a local initialised from a .toSet() chain.
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, x: Int): Boolean {
                    val s = xs.map { it + 1 }.toSet()
                    return x !in s
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "!in on a .toSet() local must use .has():\n$js")
    }

    @Test
    fun `contains on a Set-typed local emits has`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val s = mutableSetOf(1, 2)
                    return s.contains(x)
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertFalse(js.contains(".includes("), "Set.contains must use .has():\n$js")
    }

    // --- Element-equality gate: scalar sites stay native --------------------------

    @Test
    fun `scalar-keyed set and map sites emit no equality helpers`() {
        // The comparer gate answers null for every scalar/String element and key, so these sites
        // must stay byte-identical native emissions — the helpers are the structural path's cost.
        val js =
            transpileSource(
                """
                fun f(x: Int): String {
                    val s = setOf(1, 2)
                    val m = mutableMapOf("a" to 1)
                    m["b"] = 2
                    m.put("c", 3)
                    val u = (s union setOf(3)).size
                    return "${'$'}{x in s}/${'$'}{s.contains(x)}/${'$'}{m["a"]}/${'$'}{m.containsKey("a")}/${'$'}u"
                }
                """.trimIndent(),
            )
        assertContains(js, ".has(")
        assertContains(js, ".get(")
        for (helper in listOf("ktox_hasBy", "ktox_entryBy", "ktox_dedupeBy", "ktox_entriesDedupeBy")) {
            assertFalse(js.contains(helper), "a scalar site must not pay for $helper:\n$js")
        }
    }

    @Test
    fun `structural set and map sites route through the comparer helpers`() {
        val js =
            transpileSource(
                """
                data class P(val a: Int)

                fun f(p: P): String {
                    val s = setOf(P(1), P(1))
                    val m = mapOf(P(1) to "x")
                    return "${'$'}{p in s}/${'$'}{m[p]}"
                }
                """.trimIndent(),
            )
        assertContains(js, "ktox_dedupeBy")
        assertContains(js, "ktox_hasBy")
        assertContains(js, "ktox_entryBy")
        assertContains(js, "P.__ktox_eq")
    }

    @Test
    fun `in on a List still uses includes`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): Boolean {
                    val l = listOf(1, 2, 3)
                    return x in l
                }
                """.trimIndent(),
            )
        assertContains(js, ".includes(")
        assertFalse(js.contains(".has("), "List membership must stay .includes():\n$js")
    }

    // --- Sorts ------------------------------------------------------------------

    @Test
    fun `sortedByDescending emits a sort, not a bare method call`() {
        val js =
            transpileSource(
                """
                data class T(val tier: Int)
                fun f(ts: List<T>) = ts.sortedByDescending { it.tier }
                """.trimIndent(),
            )
        assertContains(js, ".sort(")
        assertFalse(js.contains(".sortedByDescending("), "sortedByDescending must map to .sort():\n$js")
    }

    @Test
    fun `sortedDescending emits a sort`() {
        val js = transpileSource("fun f(xs: List<Int>) = xs.sortedDescending()")
        assertContains(js, ".sort(")
        assertFalse(js.contains(".sortedDescending("), "sortedDescending must map to .sort():\n$js")
    }

    @Test
    fun `sorted emits a comparator, not a bare lexicographic sort`() {
        // Bare .sort() sorts numbers as strings ([3,10,2] -> [10,2,3]); a comparator is required.
        // The comparator is now a three-way that prefers a user `compareTo`: with a plain `<`/`>` a
        // `Comparable` data class compared false BOTH ways, so the comparator answered 0 for every
        // pair and `sorted()` returned the list in SOURCE order with no error at all.
        val js = transpileSource("fun f(xs: List<Int>) = xs.sorted()")
        assertContains(js, "[...__a].sort(__t)")
        assertContains(js, "typeof __x.compareTo === \"function\"")
        assertFalse(js.contains(".sort()"), "sorted() must supply a comparator:\n$js")
    }
    // -------------------------------------------------------------------------
    // Container-shape-sensitive mutators (KTOX-ISSUES #54): JS Set/Map are real
    // Set/Map objects, so Array lowerings are TypeErrors or silent no-ops on them.
    // -------------------------------------------------------------------------

    @Test
    fun `remove on MutableMap emits delete, not splice`() {
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>) {
                m.remove("a")
            }
            """.trimIndent()
        )
        assertContains(js, """m.delete("a")""")
        assertFalse(js.contains(".splice("), "map remove must not use the Array splice lowering:\n$js")
    }

    @Test
    fun `clear on MutableMap emits Map clear, not length assignment`() {
        val js = transpileSource(
            """
            fun f(m: MutableMap<String, Int>) {
                m.clear()
            }
            """.trimIndent()
        )
        assertContains(js, "m.clear()")
        assertFalse(js.contains("m.length = 0"), "map clear must not zero .length:\n$js")
    }

    @Test
    fun `size on MutableMap emits dot-size, not dot-length`() {
        val js = transpileSource("fun f(m: MutableMap<String, Int>) = m.size")
        assertContains(js, "m.size")
        assertFalse(js.contains("m.length"), "map size must read .size:\n$js")
    }

    @Test
    fun `add on MutableSet emits Set add, not push`() {
        val js = transpileSource(
            """
            fun f(s: MutableSet<String>) {
                s.add("a")
            }
            """.trimIndent()
        )
        assertContains(js, """s.add("a")""")
        assertFalse(js.contains(".push("), "set add must not use the Array push lowering:\n$js")
    }

    @Test
    fun `remove on MutableList keeps the splice lowering`() {
        val js = transpileSource(
            """
            fun f(xs: MutableList<String>) {
                xs.remove("a")
            }
            """.trimIndent()
        )
        assertContains(js, ".splice(")
    }

    @Test
    fun `remove on a member-property MutableMap emits delete`() {
        // The receiver is a class property with an INFERRED map type, called from a different
        // method — the shape pocket2 KTOX-ISSUES #137 showed misclassifying (imported/member
        // receivers resolved to nothing, so map ops fell back to the Array lowerings).
        val js = transpileSource(
            """
            class Bag {
                private val items = mutableMapOf<Int, String>()

                fun drop(k: Int) {
                    items.remove(k)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".delete(k)")
        assertFalse(js.contains(".splice("), "member-map remove must not use the Array splice lowering:\n$js")
    }

    @Test
    fun `member-property MutableSet lowers add, remove and contains to Set ops`() {
        val js = transpileSource(
            """
            class Bag {
                private val seen = mutableSetOf<Int>()

                fun visit(k: Int) {
                    if (seen.contains(k)) return
                    seen.add(k)
                }

                fun forget(k: Int) {
                    seen.remove(k)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".has(k)")
        assertContains(js, ".add(k)")
        assertContains(js, ".delete(k)")
        assertFalse(js.contains(".push("), "member-set add must not use the Array push lowering:\n$js")
        assertFalse(js.contains(".splice("), "member-set remove must not use the Array splice lowering:\n$js")
        assertFalse(js.contains(".includes("), "member-set contains must use .has():\n$js")
    }

    @Test
    fun `stdlib lowerings apply behind safe calls`() {
        // #140: `units?.forEachIndexed { i, u -> }` emitted the RAW Kotlin name (TypeError —
        // JS arrays have no forEachIndexed) with the Kotlin (index, element) param order.
        // Only the scope-function subset was routed through the lowering table.
        val js = transpileSource(
            """
            class Frame {
                private var units: List<String>? = null

                fun show() {
                    units?.forEachIndexed { i, unitId ->
                        println(unitId + i)
                    }
                }

                fun count(): Int? = units?.count { it.isNotEmpty() }
            }
            """.trimIndent()
        )
        assertContains(js, ".forEach((unitId, i) =>")
        assertFalse(js.contains("forEachIndexed"), "safe-call forEachIndexed must lower to forEach:\n$js")
        assertContains(js, ".filter(")
        assertFalse(Regex("""\.count\(\(""").containsMatchIn(js), "safe-call count must lower to filter().length:\n$js")
    }

    @Test
    fun `chain ops on a Set iterate an Array snapshot`() {
        // JS Set has no .filter/.map — `set.filter(...)` is a TypeError at runtime.
        val js = transpileSource(
            """
            class Bag {
                private val seen = mutableSetOf<Int>()

                fun evens(): List<Int> = seen.filter { it % 2 == 0 }

                fun doubled(): List<Int> = seen.map { it * 2 }
            }
            """.trimIndent()
        )
        assertContains(js, "Array.from(this.seen).filter(")
        assertContains(js, "Array.from(this.seen).map(")
    }

    @Test
    fun `isEmpty on Set and Map reads size, not length`() {
        // `.length` is undefined on Set/Map, so `set.length === 0` is ALWAYS-false — a
        // silent wrong, not even a TypeError.
        val js = transpileSource(
            """
            fun f(s: Set<Int>, m: Map<String, Int>): Boolean = s.isEmpty() || m.isNotEmpty()
            """.trimIndent()
        )
        assertContains(js, "s.size === 0")
        assertContains(js, "m.size > 0")
        assertFalse(js.contains(".length"), "Set/Map emptiness must read .size:\n$js")
    }
    // -------------------------------------------------------------------------
    // Stdlib classification vs same-named user members (KTOX-ISSUES #55): a user
    // class declaring `add` must not poison collection `add` on receivers the
    // symbol table can't attribute (inferred-type locals, class properties).
    // -------------------------------------------------------------------------

    @Test
    fun `collection add survives a user class declaring add - local receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            fun f() {
                val xs = mutableListOf<Int>()
                xs.add(1)
            }
            """.trimIndent()
        )
        assertContains(js, "xs.push(1)")
        assertFalse(js.contains("xs.add(1)"), "list add must not emit a raw method call:\n$js")
    }

    @Test
    fun `collection add survives a user class declaring add - class property receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Handler {
                private var listeners = mutableListOf<Int>()

                fun register(l: Int) {
                    listeners.add(l)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".push(l)")
        assertFalse(js.contains("listeners.add(l)"), "property list add must not emit a raw method call:\n$js")
    }

    @Test
    fun `user class add on a TYPED receiver stays a method call`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            fun f(a: Vec, b: Vec): Vec = a.add(b)
            """.trimIndent()
        )
        assertContains(js, "a.add(b)")
        assertFalse(js.contains("a.push("), "user method must not be hijacked by the stdlib lowering:\n$js")
    }
    @Test
    fun `collection add survives on a declared-return-type function call receiver`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Inv {
                private val items = mutableListOf<Int>()

                fun items(): MutableList<Int> = items

                fun put(item: Int) {
                    items().add(item)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".push(item)")
    }

    @Test
    fun `collection add survives on a property-read receiver of a source class`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Ev {
                val disables: MutableList<String> = mutableListOf()
            }

            fun f(event: Ev) {
                event.disables.add("x")
            }
            """.trimIndent()
        )
        assertContains(js, """.push("x")""")
    }

    @Test
    fun `collection add survives on a null-checked local read out of a map`() {
        // The map VALUE type (last type argument) is the indexed-access element type, so a
        // nullable local read out of the map classifies as a collection receiver even with a
        // user `add` in scope — the lua twin is pinned in TranspilerMapFunctionsTest.
        val js = transpileSource(
            """
            class Panel
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Shop {
                private val optionsByTier = mutableMapOf<Int, MutableList<Panel>>()

                fun place(tier: Int, opt: Panel) {
                    if (!optionsByTier.containsKey(tier)) {
                        optionsByTier[tier] = mutableListOf()
                    }
                    val tierOptions = optionsByTier[tier]
                    if (tierOptions != null) {
                        tierOptions.add(opt)
                    }
                }
            }
            """.trimIndent()
        )
        assertContains(js, "tierOptions.push(opt)")
        assertFalse(js.contains("tierOptions.add("), "map-value list add must not emit a raw method call:\n$js")
    }

    @Test
    fun `collection add and addAll survive on a non-null-asserted indexed map value`() {
        val js = transpileSource(
            """
            class Vec {
                fun add(other: Vec): Vec = other
            }

            class Shop {
                private val remappings = mutableMapOf<String, MutableList<String>>()

                fun remap(k: String, v: String) {
                    remappings[k]!!.add(v)
                }

                fun remapAll(k: String, vs: List<String>) {
                    remappings[k]!!.addAll(vs)
                }
            }
            """.trimIndent()
        )
        assertContains(js, ".push(v)")
        assertFalse(js.contains(".add(v)"), "indexed map-value add must not emit a raw method call:\n$js")
        assertFalse(js.contains(".addAll("), "indexed map-value addAll must not emit a raw method call:\n$js")
    }

    // --- The *Indexed family + withIndex ---------------------------------------
    // Kotlin's indexed lambda is (index, element); a JS Array callback passes (element, index),
    // so the emitted arrow must SWAP the param names, and the method must be the plain JS
    // .forEach/.map — never a bare `.forEachIndexed(...)` (not a function at runtime).

    @Test
    fun `forEachIndexed lowers to forEach with swapped params`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<String>) {
                    xs.forEachIndexed { i, s -> println(s + i) }
                }
                """.trimIndent(),
            )
        // element name (s) first, index name (i) second — the JS callback order.
        assertContains(js, ".forEach((s, i) =>")
        assertFalse(js.contains(".forEachIndexed("), "must not emit a bare .forEachIndexed call:\n$js")
    }

    @Test
    fun `mapIndexed lowers to map with swapped params`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>): List<Int> = xs.mapIndexed { i, v -> v * i }
                """.trimIndent(),
            )
        assertContains(js, ".map((v, i) =>")
        assertFalse(js.contains(".mapIndexed("), "must not emit a bare .mapIndexed call:\n$js")
    }

    @Test
    fun `withIndex emits the runtime's IndexedValue, an index-value array read by name`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<String>) {
                    for ((i, s) in xs.withIndex()) {
                        println(s + i)
                    }
                }
                """.trimIndent(),
            )
        // An [index, value] array, so `(i, s)` array-destructuring binds i=index, s=value, whose class reads
        // .index/.value and prints as Kotlin's IndexedValue does.
        assertContains(js, "Array.from(")
        assertContains(js, "new ktox_IndexedValue(i, v)")
        assertFalse(js.contains(".withIndex("), "must not emit a bare .withIndex call:\n$js")
    }

    @Test
    fun `filterIndexed lowers to filter with swapped params`() {
        val js = transpileSource("fun f(xs: List<Int>): List<Int> = xs.filterIndexed { i, v -> i != v }")
        assertContains(js, ".filter((v, i) =>")
        assertFalse(js.contains(".filterIndexed("), "must not emit a bare .filterIndexed call:\n$js")
    }

    // --- Index lookups and slicing ---------------------------------------------

    @Test
    fun `indexOfFirst lowers to findIndex`() {
        val js = transpileSource("fun f(xs: List<Int>) = xs.indexOfFirst { it > 2 }")
        assertContains(js, ".findIndex(")
        assertFalse(js.contains(".indexOfFirst("), "must not emit a bare .indexOfFirst call:\n$js")
    }

    @Test
    fun `indexOfLast lowers to findLastIndex`() {
        val js = transpileSource("fun f(xs: List<Int>) = xs.indexOfLast { it > 2 }")
        assertContains(js, ".findLastIndex(")
        assertFalse(js.contains(".indexOfLast("), "must not emit a bare .indexOfLast call:\n$js")
    }

    // This test READ `.slice(0, 2)` as the correct lowering, and that assertion is what kept the
    // clamping bug green: `Array.prototype.slice` answers a slice for a range the list does not
    // hold, where Kotlin reports the bad bound. The bare-call guard below is the half worth
    // keeping — it is why the name is still checked — but the target is now the runtime helper
    // that carries Kotlin's contract. Bounds are EXECUTED in JsSubListBoundsTest.
    @Test
    fun `subList lowers to the bounds-checking helper, not a bare slice`() {
        val js = transpileSource("fun f(xs: List<Int>) = xs.subList(0, 2)")
        assertContains(js, "ktox_subList(")
        assertFalse(js.contains(".subList("), "must not emit a bare .subList call:\n$js")
    }

    // --- Collection + / - -------------------------------------------------------
    // JS applies its NUMERIC/STRING operators to arrays and Maps, so a raw `+` silently
    // yields a comma-joined string rather than a combined collection — and never throws.

    @Test
    fun `List plus element emits concat`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, x: Int): List<Int> = xs + x
                """.trimIndent(),
            )
        assertContains(js, "xs.concat(x)")
    }

    @Test
    fun `List plus List emits concat`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, ys: List<Int>): List<Int> = xs + ys
                """.trimIndent(),
            )
        assertContains(js, "xs.concat(ys)")
    }

    @Test
    fun `listOf constructor plus element emits concat`() {
        val js = transpileSource("fun f(x: Int): List<Int> = listOf(1, 2) + x")
        assertContains(js, "[1, 2].concat(x)")
    }

    @Test
    fun `List plus-assign emits a concat reassignment`() {
        val js =
            transpileSource(
                """
                fun f(x: Int): List<Int> {
                    var xs = listOf(1)
                    xs += x
                    return xs
                }
                """.trimIndent(),
            )
        assertContains(js, "xs = xs.concat(x)")
    }

    @Test
    fun `List minus element removes only the first occurrence`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, x: Int): List<Int> = xs - x
                """.trimIndent(),
            )
        assertContains(js, ".indexOf(__b)")
        assertFalse(js.contains("xs - x"), "list minus must not emit numeric subtraction:\n$js")
    }

    @Test
    fun `List minus List removes every occurrence`() {
        val js =
            transpileSource(
                """
                fun f(xs: List<Int>, ys: List<Int>): List<Int> = xs - ys
                """.trimIndent(),
            )
        assertContains(js, "!__b.includes(__e)")
    }

    @Test
    fun `Map plus pair emits an entry-spread rebuild`() {
        val js =
            transpileSource(
                """
                fun f(m: Map<String, Int>): Map<String, Int> = m + ("a" to 1)
                """.trimIndent(),
            )
        // The pair drops in as a single entry — NOT spread, which would splay "a" and 1 into
        // two bogus entries. (Kotlin's precedence forces the parens, which survive harmlessly.)
        assertContains(js, """new Map([...m, (new ktox_Pair("a", 1))])""")
    }

    @Test
    fun `Map plus Map emits an entry-spread merge`() {
        val js =
            transpileSource(
                """
                fun f(a: Map<String, Int>, b: Map<String, Int>): Map<String, Int> = a + b
                """.trimIndent(),
            )
        assertContains(js, "new Map([...a, ...b])")
    }

    // --- Infix `to` -------------------------------------------------------------
    // A Pair is a two-element array here (`.first`/`.second` read `[0]`/`[1]`), and the `to`
    // keyword surviving into the output is a JS SyntaxError rather than a silent mis-evaluation.

    @Test
    fun `to outside a map constructor builds the runtime's Pair`() {
        val js = transpileSource("""fun f(): Pair<String, Int> = "a" to 1""")
        assertContains(js, """new ktox_Pair("a", 1)""")
        assertFalse(js.contains(" to "), "the `to` keyword must not survive into JS:\n$js")
    }

    @Test
    fun `to inside listOf builds the runtime's Pairs`() {
        val js = transpileSource("""fun f(): List<Pair<String, Int>> = listOf("a" to 1, "b" to 2)""")
        assertContains(js, """[new ktox_Pair("a", 1), new ktox_Pair("b", 2)]""")
        assertFalse(js.contains(" to "), "the `to` keyword must not survive into JS:\n$js")
    }

    @Test
    fun `Int plus Int stays a bare addition`() {
        val js = transpileSource("fun f(a: Int, b: Int): Int = a + b")
        assertContains(js, "a + b")
        assertFalse(js.contains(".concat("), "numeric addition must not route through concat:\n$js")
    }

    @Test
    fun `String plus String stays a bare addition`() {
        val js = transpileSource("fun f(a: String, b: String): String = a + b")
        assertContains(js, "a + b")
        assertFalse(js.contains(".concat("), "string concatenation must not route through Array concat:\n$js")
    }
}
