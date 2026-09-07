package com.isycat.ktox.js

import com.isycat.ktox.core.KtoxUnsupportedException
import org.junit.Assume.assumeTrue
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
 * EXECUTED under node with ONLY the plain runtime (ktox_lib.js) loaded — the map arm's
 * `ktox_getValue` must resolve outside panorama.
 */
class JsPropertyDelegationTest {
    private val tempDir: File = Files.createTempDirectory("ktox-js-property-delegation").toFile()

    private val nodeOnPath: Boolean by lazy {
        runCatching {
            ProcessBuilder("node", "--version").redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }

    private fun transpile(source: String): String {
        val transpiler = KotlinToJsTranspiler(useV8 = true)
        return try {
            val file = File(tempDir, "Test.kt").apply { writeText(source.trimIndent()) }
            transpiler.transpile(file, allSourceFiles = listOf(file))
        } finally {
            transpiler.close()
        }
    }

    private fun assertProbe(
        source: String,
        expected: String,
    ) {
        assumeTrue("no node on PATH — skipping the JS runtime contract", nodeOnPath)
        val js = transpile(source)
        val script =
            "\"use strict\";\nvar $ = { Msg: function () {} };\n" + KtoxJsRuntime.lib + "\n" + js + "\n" +
                "const got = String(probe());\n" +
                "if (got !== \"$expected\") { console.log(\"probe() answered \" + got); process.exit(1); }\n"
        val file = File(tempDir, "property-delegation.js").apply { writeText(script) }
        val process = ProcessBuilder("node", file.absolutePath).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "expected $expected:\n$output")
    }

    @Test
    fun `a custom delegate routes member and top-level reads through getValue`() {
        // The top-level half also pins the old `const topTag;` — a SyntaxError that lost the
        // whole module at load.
        assertProbe(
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
            "real:tag/top:topTag",
        )
    }

    @Test
    fun `a delegated var write runs setValue`() {
        assertProbe(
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
            "init/set:x",
        )
    }

    @Test
    fun `a map-backed property reads the value and a miss throws`() {
        assertProbe(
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
            "m/THREW",
        )
    }

    @Test
    fun `a companion custom delegate emits a static accessor`() {
        val js =
            transpile(
                """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                }

                class Registry {
                    companion object {
                        val entry: String by Const("e")
                    }
                }

                fun probe(): String = Registry.entry
                """,
            )
        assertContains(js, "static getEntry()", message = "companion accessor must be static:\n$js")
        assertProbe(
            """
                import kotlin.reflect.KProperty

                class Const(private val v: String) {
                    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
                }

                class Registry {
                    companion object {
                        val entry: String by Const("e")
                    }
                }

                fun probe(): String = Registry.entry
            """,
            "e",
        )
    }

    @Test
    fun `lateinit stays a plain undefined field with no accessor routing`() {
        // Pins the RECORDED decision: lateinit reads answer undefined where Kotlin throws — the
        // hasDelegate() routing must not capture it.
        assertProbe(
            """
                class Late {
                    lateinit var name: String
                }

                fun probe(): String {
                    val n: String? = Late().name
                    return if (n == null) "undef" else n
                }
            """,
            "undef",
        )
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
        assertProbe(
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
            "init/watched:init>a;cur=a|watched:a>a;cur=a|watched:a>b;cur=b|",
        )
    }

    @Test
    fun `a vetoable delegate gates the write on the callback's last expression`() {
        assertProbe(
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
            "5/7/5->3;at=5|5->7;at=5|",
        )
    }

    @Test
    fun `a notNull delegate throws on unassigned read naming the property`() {
        // MANDATORY guard for the undefined-vs-null trap: if the emitter ever elides the
        // holder's `= null` initializer, the unassigned field is `undefined` and a strict
        // `=== null` guard would silently answer undefined — the exact silent nil this
        // lowering exists to kill.
        assertProbe(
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
            "THREW:count/42",
        )
    }

    @Test
    fun `top-level observable and notNull delegates work`() {
        // The top-level halves also pin the old `const x;` SyntaxError shape — a top-level
        // delegate must never emit an initializer-less const.
        assertProbe(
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
            "t/topWatched:t>x|THREW/9",
        )
    }

    @Test
    fun `a companion notNull delegate emits a static accessor`() {
        val source =
            """
                import kotlin.properties.Delegates

                class Registry {
                    companion object {
                        var entry: String by Delegates.notNull()
                    }
                }

                fun probe(): String {
                    var unassigned = "?"
                    try {
                        unassigned = Registry.entry
                    } catch (e: Exception) {
                        unassigned = "THREW"
                    }
                    Registry.entry = "e"
                    return unassigned + "/" + Registry.entry
                }
            """
        val js = transpile(source.trimIndent())
        assertContains(js, "static getEntry()", message = "companion accessor must be static:\n$js")
        assertProbe(source, "THREW/e")
    }

    @Test
    fun `a named-argument observable maps its arguments by parameter`() {
        assertProbe(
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
            "i/i>z",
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
    fun `a provideDelegate provider stores what it provides, once`() {
        // The holder used to store the PROVIDER while the accessor called getValue on it — a
        // TypeError at first read, from a green build. Kotlin calls provideDelegate ONCE, at
        // property initialization, with the property's name; every read then goes through the
        // PROVIDED delegate's getValue.
        assertProbe(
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
            "real@tag:tag/real@tag:tag/top@topTag:topTag/1",
        )
    }

    @Test
    fun `a provided delegated var writes through the provided setValue`() {
        assertProbe(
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
            "init/set:stored",
        )
    }

    /**
     * A delegate whose type is a Map SUBTYPE the frontend knows only through its bound — a type
     * parameter `M : Map<String, String>`, `M : MutableMap<…>` — is the map arm: the classifier
     * is the type's supertypes, not its spelling. The name-keyed set missed it and refused the
     * property as "compiled code no target emits".
     */
    @Test
    fun `a map-backed property through a Map subtype reads and writes the map`() {
        assertProbe(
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
            "n/w2",
        )
    }

    /**
     * The `Delegates` factories are told by their descriptors — the standard library's
     * `kotlin.properties.Delegates` members — so an import-aliased spelling inlines exactly as the
     * dot-qualified one does.
     */
    @Test
    fun `an import-aliased Delegates factory inlines like the qualified spelling`() {
        assertProbe(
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
            "init>a>b/seen:init->a,a->b",
        )
    }
}
