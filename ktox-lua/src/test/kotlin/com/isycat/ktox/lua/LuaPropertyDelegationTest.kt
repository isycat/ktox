package com.isycat.ktox.lua

import com.isycat.ktox.core.KtoxUnsupportedException
import org.luaj.vm2.lib.jse.JsePlatform
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Property delegation (`by`) beyond `lazy`: custom source-declared delegates and map-backed
 * properties WORK; everything the lowering cannot do faithfully fails the BUILD.
 *
 * EXECUTED, because every defect here was silent: the delegate expression was discarded, the
 * property emitted as a plain nil field, and `getValue`/`setValue` never ran.
 */
class LuaPropertyDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-lua-property-delegation").toFile()

    private fun transpile(source: String): String {
        val transpiler = KotlinToLuaTranspiler()
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun probe(source: String): String {
        val lua = transpile(source)
        val globals = JsePlatform.standardGlobals()
        val lib = checkNotNull(javaClass.getResource("/ktox-lib.lua")) { "ktox-lib.lua not on classpath" }
        globals.load(lib.readText(), "ktox-lib.lua").call()
        globals.load(lua, "@Test.lua").call()
        return globals.get("probe").call().tojstring()
    }

    @Test
    fun `a custom delegate routes member and top-level reads through getValue`() {
        assertEquals(
            "real:tag/top:topTag",
            probe(
                """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "${'$'}v:${'$'}{property.name}"
                }

                class Tagged {
                    val tag: String by Const("real")
                }

                val topTag: String by Const("top")

                fun probe(): String = Tagged().tag + "/" + topTag
                """,
            ),
        )
    }

    @Test
    fun `a delegated var write runs setValue`() {
        assertEquals(
            "init/set:x",
            probe(
                """
                import kotlin.reflect.KProperty

                class Box {
                    var stored: String = "init"

                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = stored

                    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
                        stored = "set:${'$'}value"
                    }
                }

                class Mutable {
                    val box = Box()
                    var slot: String by box
                }

                fun probe(): String {
                    val m = Mutable()
                    val before = m.slot
                    m.slot = "x"
                    return before + "/" + m.slot
                }
                """,
            ),
        )
    }

    @Test
    fun `a map-backed property reads the value and a miss raises`() {
        assertEquals(
            "m/THREW",
            probe(
                """
                class Mapped(private val src: Map<String, String>) {
                    val mapped: String by src
                }

                class Missing(private val src: Map<String, String>) {
                    val absent: String by src
                }

                fun probe(): String {
                    val hit = Mapped(mapOf("mapped" to "m")).mapped
                    var missed = "?"
                    try {
                        missed = Missing(mapOf("other" to "x")).absent
                    } catch (e: Exception) {
                        missed = "THREW"
                    }
                    return hit + "/" + missed
                }
                """,
            ),
        )
    }

    @Test
    fun `a lateinit read before its assignment throws, with no accessor routing`() {
        // Kotlin throws UninitializedPropertyAccessException for a read of a lateinit property nothing has assigned
        // yet (core's LATEINIT_READ; the field is nil until then, and used to be answered as such). The
        // hasDelegate() routing must not capture the property either way: the read stays the field's.
        assertEquals(
            "lateinit property name has not been initialized|ann",
            probe(
                """
                class Late {
                    lateinit var name: String
                }

                fun probe(): String {
                    val late = Late()
                    val before =
                        try {
                            late.name
                        } catch (e: UninitializedPropertyAccessException) {
                            e.message ?: "?"
                        }
                    late.name = "ann"
                    return before + "|" + late.name
                }
                """,
            ),
        )
    }

    @Test
    fun `a non-delegate KProperty parameter is left untouched`() {
        // Guards the retype's SCOPE: only delegate operators are lowered — a plain function
        // keeps its parameter and its member read exactly as written.
        val lua =
            transpile(
                """
                import kotlin.reflect.KProperty

                fun log(p: KProperty<*>): String = p.name
                """,
            )
        assertContains(lua, "p.name", message = "a non-operator KProperty param must not be retyped:\n$lua")
    }

    @Test
    fun `a delegated local is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Const(private val v: String) {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                    }

                    fun probe(): String {
                        val v: String by Const("loc")
                        return v
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "LOCAL")
    }

    @Test
    fun `an observable delegate fires its callback after every write`() {
        // One probe pins the whole ObservableProperty contract: the initial value reads back
        // before any write, the callback fires on EVERY write (old == new included), the
        // KProperty parameter is the property's source name, and a getter read inside the
        // callback sees the NEW value (the write happens before the callback).
        assertEquals(
            "init/watched:init>a;cur=a|watched:a>a;cur=a|watched:a>b;cur=b|",
            probe(
                """
                import kotlin.properties.Delegates

                class Observed {
                    var log = ""
                    var watched: String by Delegates.observable("init") { p, old, new ->
                        log = log + p + ":" + old + ">" + new + ";cur=" + watched + "|"
                    }
                }

                fun probe(): String {
                    val o = Observed()
                    val before = o.watched
                    o.watched = "a"
                    o.watched = "a"
                    o.watched = "b"
                    return before + "/" + o.log
                }
                """,
            ),
        )
    }

    @Test
    fun `an observable callback's own labeled return exits the callback alone`() {
        // The write still lands (it precedes the callback), only the logging is skipped.
        assertEquals(
            "skip/init>a|",
            probe(
                """
                import kotlin.properties.Delegates

                class Observed {
                    var log = ""
                    var watched: String by Delegates.observable("init") { _, old, new ->
                        if (new == "skip") return@observable
                        log = log + old + ">" + new + "|"
                    }
                }

                fun probe(): String {
                    val o = Observed()
                    o.watched = "a"
                    o.watched = "skip"
                    return o.watched + "/" + o.log
                }
                """,
            ),
        )
    }

    @Test
    fun `a vetoable delegate gates the write on the callback's last expression`() {
        // Multi-statement body: the side effect runs for BOTH writes (the split moves every
        // statement but the last), a getter read inside the body sees the OLD value, the
        // rejected write leaves the property unchanged, and the accepted one lands.
        assertEquals(
            "5/7/5->3;at=5|5->7;at=5|",
            probe(
                """
                import kotlin.properties.Delegates

                class Gated {
                    var trace = ""
                    var level: Int by Delegates.vetoable(5) { _, old, new ->
                        trace = trace + old + "->" + new + ";at=" + level + "|"
                        new >= old
                    }
                }

                fun probe(): String {
                    val g = Gated()
                    g.level = 3
                    val afterReject = g.level
                    g.level = 7
                    return "" + afterReject + "/" + g.level + "/" + g.trace
                }
                """,
            ),
        )
    }

    @Test
    fun `a notNull delegate throws on unassigned read naming the property`() {
        assertEquals(
            "THREW:count/42",
            probe(
                """
                import kotlin.properties.Delegates

                class Holder {
                    var count: Int by Delegates.notNull()
                }

                fun probe(): String {
                    val h = Holder()
                    var unassigned = "?"
                    try {
                        unassigned = "" + h.count
                    } catch (e: Exception) {
                        unassigned = if ((e.message ?: "").contains("count")) "THREW:count" else "THREW:?"
                    }
                    h.count = 42
                    return unassigned + "/" + h.count
                }
                """,
            ),
        )
    }

    @Test
    fun `top-level observable and notNull delegates work`() {
        assertEquals(
            "t/topWatched:t>x|THREW/9",
            probe(
                """
                import kotlin.properties.Delegates

                var topLog = ""

                var topWatched: String by Delegates.observable("t") { p, old, new ->
                    topLog = topLog + p + ":" + old + ">" + new + "|"
                }

                var seed: Int by Delegates.notNull()

                fun probe(): String {
                    val before = topWatched
                    topWatched = "x"
                    var unassigned = "?"
                    try {
                        unassigned = "" + seed
                    } catch (e: Exception) {
                        unassigned = "THREW"
                    }
                    seed = 9
                    return before + "/" + topLog + unassigned + "/" + seed
                }
                """,
            ),
        )
    }

    @Test
    fun `a named-argument observable maps its arguments by parameter`() {
        assertEquals(
            "i/i>z",
            probe(
                """
                import kotlin.properties.Delegates

                class Observed {
                    var log = ""
                    var watched: String by Delegates.observable(
                        onChange = { _, old, new -> log = old + ">" + new },
                        initialValue = "i",
                    )
                }

                fun probe(): String {
                    val o = Observed()
                    val before = o.watched
                    o.watched = "z"
                    return before + "/" + o.log
                }
                """,
            ),
        )
    }

    @Test
    fun `a stored Delegates instance is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates
                    import kotlin.properties.ReadWriteProperty

                    class Observed {
                        val saved: ReadWriteProperty<Any?, String> =
                            Delegates.observable("i") { _, _, _ -> }
                        var watched: String by saved
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "DIRECT")
        assertContains(failure.message ?: "", "kotlin.properties.Delegates")
    }

    @Test
    fun `a non-literal observable callback is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates
                    import kotlin.reflect.KProperty

                    fun onChange(p: KProperty<*>, old: String, new: String) {}

                    class Observed {
                        var watched: String by Delegates.observable("i", ::onChange)
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "LITERAL lambda")
    }

    @Test
    fun `a KProperty member other than name in an observable callback is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    class Observed {
                        var log = ""
                        var watched: String by Delegates.observable("i") { p, _, _ ->
                            log = p.returnType.toString()
                        }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "returnType")
    }

    @Test
    fun `a valued labeled return in a vetoable callback is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    class Gated {
                        var level: Int by Delegates.vetoable(5) { _, old, new ->
                            if (new < 0) return@vetoable false
                            new >= old
                        }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "return@vetoable")
    }

    @Test
    fun `a declaration shadowing an observable callback parameter is rejected loudly`() {
        // The inlining rewrites the parameter's references BY NAME, so a shadowing inner
        // declaration would silently capture the wrong value — rejected instead.
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    class Observed {
                        var log = ""
                        var watched: String by Delegates.observable("i") { _, old, new ->
                            listOf("x").forEach { new -> log = log + new }
                            log = log + old
                        }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "SHADOWS")
    }

    @Test
    fun `a local Delegates observable still rejects as LOCAL`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.Delegates

                    fun probe(): String {
                        var watched: String by Delegates.observable("i") { _, _, _ -> }
                        return watched
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "LOCAL")
    }

    @Test
    fun `a KProperty member other than name is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.reflect.KProperty

                    class Reflective {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String =
                            property.returnType.toString()
                    }

                    class User {
                        val x: String by Reflective()
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "returnType")
    }

    @Test
    fun `a compiled classpath delegate is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    val seeded: String by lazyOf("x")

                    fun probe(): String = seeded
                    """,
                )
            }
        assertContains(failure.message ?: "", "compiled code")
    }

    @Test
    fun `an unresolvable delegate is rejected loudly`() {
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    class User {
                        val x: String by Unknown()
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "cannot lower `by`")
    }

    @Test
    fun `a provideDelegate provider stores what it provides, once`() {
        // The holder used to store the PROVIDER while the accessor called getValue on it — a nil
        // method at first read, from a green build. Kotlin calls provideDelegate ONCE, at property
        // initialization, with the property's name; every read then goes through the PROVIDED
        // delegate's getValue.
        assertEquals(
            "real@tag:tag/real@tag:tag/top@topTag:topTag/1",
            probe(
                """
                import kotlin.reflect.KProperty

                var made = 0

                class Held(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "${'$'}v:${'$'}{property.name}"
                }

                class Provider(private val v: String) {
                    operator fun provideDelegate(thisRef: Any?, property: KProperty<*>): Held {
                        if (property.name == "tag") made = made + 1
                        return Held(v + "@" + property.name)
                    }
                }

                class Tagged {
                    val tag: String by Provider("real")
                }

                val topTag: String by Provider("top")

                fun probe(): String {
                    val t = Tagged()
                    return t.tag + "/" + t.tag + "/" + topTag + "/" + made
                }
                """,
            ),
        )
    }

    @Test
    fun `a provided delegated var writes through the provided setValue`() {
        assertEquals(
            "init/set:stored",
            probe(
                """
                import kotlin.reflect.KProperty

                class HeldVar {
                    var cell: String = "init"

                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = cell

                    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
                        cell = value + ":" + property.name
                    }
                }

                class Provider {
                    operator fun provideDelegate(thisRef: Any?, property: KProperty<*>): HeldVar = HeldVar()
                }

                class Box {
                    var stored: String by Provider()
                }

                fun probe(): String {
                    val b = Box()
                    val first = b.stored
                    b.stored = "set"
                    return first + "/" + b.stored
                }
                """,
            ),
        )
    }

    @Test
    fun `a compiled provideDelegate still rejects the build loudly`() {
        // The stdlib's SAM provider (PropertyDelegateProvider) is compiled code no target emits;
        // what matters is that the build FAILS rather than storing the provider and answering nil
        // at first read. (This shape rejects through the could-not-name-getValue arm — analysis
        // answers null for the whole SAM binding.)
        val failure =
            assertFailsWith<KtoxUnsupportedException> {
                transpile(
                    """
                    import kotlin.properties.PropertyDelegateProvider
                    import kotlin.reflect.KProperty

                    class Const {
                        operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "x"
                    }

                    class User {
                        val x: String by PropertyDelegateProvider { _: Any?, _: KProperty<*> -> Const() }
                    }
                    """,
                )
            }
        assertContains(failure.message ?: "", "cannot lower `by`")
    }

    /**
     * A delegate whose type is a Map SUBTYPE the frontend knows only through its bound — a type
     * parameter `M : Map<String, String>`, `M : MutableMap<…>` — is the map arm: the classifier
     * is the type's supertypes, not its spelling. The name-keyed set missed it and refused the
     * property as "compiled code no target emits".
     */
    @Test
    fun `a map-backed property through a Map subtype reads and writes the map`() {
        assertEquals(
            "n/w2",
            probe(
                """
                class Holder<M : Map<String, String>>(m: M) {
                    val name: String by m
                }

                class Writer<M : MutableMap<String, String>>(m: M) {
                    var word: String by m
                }

                fun probe(): String {
                    val w = Writer(mutableMapOf("word" to "w1"))
                    w.word = "w2"
                    return Holder(mapOf("name" to "n")).name + "/" + w.word
                }
                """,
            ),
        )
    }

    /**
     * The `Delegates` factories are told by their descriptors — the standard library's
     * `kotlin.properties.Delegates` members — so an import-aliased spelling inlines exactly as the
     * dot-qualified one does.
     */
    @Test
    fun `an import-aliased Delegates factory inlines like the qualified spelling`() {
        assertEquals(
            "init>a>b/seen:init->a,a->b",
            probe(
                """
                import kotlin.properties.Delegates.observable as watch

                class Tracked {
                    val seen = mutableListOf<String>()

                    var value: String by watch("init") { _, old, new -> seen.add(old + "->" + new) }
                }

                fun probe(): String {
                    val t = Tracked()
                    val first = t.value
                    t.value = "a"
                    t.value = "b"
                    return first + ">" + "a" + ">" + t.value + "/seen:" + t.seen.joinToString(",")
                }
                """,
            ),
        )
    }
}
