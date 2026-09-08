@file:KtoxLibrarySource(language = Lua::class)

package overloadlib

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.lua.Lua

/**
 * A COMPILED library with overloaded members, consumed by transpiled sources that see it on the
 * classpath only — no source declaration for the frontend to hand back (the roshandatingsim
 * shape: the lua module has `compileOnly(project(":questkit"))`). The consumer's emitted names
 * must be the names this library emits under, from the descriptor alone.
 *
 * The library's own emitted source is produced from this same file by the test, so the two
 * sides of the contract come from one declaration. `@KtoxLibrarySource` is the marker a
 * published ktox library carries — the jar bundles its transpiled output; a consumer routes
 * the file's extensions by their descriptors, marker or no marker (`overloadlib2` is the
 * marker-free twin).
 */
class Choice(
    val text: String,
)

/** The questkit shape: a vararg form beside `@NativeName` singles. */
class Voice {
    val log = mutableListOf<String>()

    fun chooses(vararg choices: Choice): String {
        log.add("vararg:" + choices.size)
        return "vararg"
    }

    @NativeName("chooses_text")
    infix fun chooses(text: String): String {
        log.add("text:" + text)
        return "text"
    }

    @NativeName("chooses_row")
    infix fun chooses(choice: Choice): String {
        log.add("row:" + choice.text)
        return "row"
    }
}

/** Unannotated overloads: emitted under parameter-typed names. */
class Pair2 {
    fun f(x: Int): String = "int:" + x

    fun f(s: String): String = "str:" + s
}

/** A questkit value shape: what the `@NativeName` forms of `objective` take. */
class ObjectiveSpec(
    val label: String,
)

/**
 * The questkit shape: an UNANNOTATED member beside `@NativeName` singles of the same Kotlin name.
 * Its base name is uncontested — no other member emits `objective` — so it emits plain, and a
 * consumer that sees only this class's descriptor calls it plain.
 */
open class QuestModule {
    val log = mutableListOf<String>()

    @NativeName("objective_spec")
    fun objective(spec: ObjectiveSpec): String {
        log.add("spec:" + spec.label)
        return "spec"
    }

    @NativeName("objective_id_spec")
    fun objective(
        id: String,
        spec: ObjectiveSpec,
    ): String {
        log.add("idspec:" + id)
        return "idspec"
    }

    fun objective(
        id: String,
        kind: Int,
        textToken: String,
        target: String = "",
        hook: String = "",
    ): String {
        log.add("plain:" + id + ":" + kind + ":" + textToken + ":" + target + ":" + hook)
        return "plain"
    }

    /** The questkit handle factory: a typed handle, defined later by invoking it. */
    fun questHandle(
        name: String,
        title: String = name,
    ): QuestDef = QuestDef(name, title)
}

/** A classpath-only value shape: constructed by a consumer that carries no transpiled artifact for it. */
data class Row(
    val id: Int,
    val label: String,
)

/** The world-hook shape questkit's typed `signal` takes. */
class WorldHook(
    val tag: String,
)

/**
 * The questkit trio: a TOP-LEVEL function beside a `@NativeName` overload of the same Kotlin
 * name. The plain form emits and is called `signal`; the annotated one `signal_hook`. A consumer
 * that sees only the compiled facade class names each call from the frontend's descriptor —
 * never from the order `Class.getMethods()` happens to list the two under.
 */
fun signal(
    hook: String,
    amount: Int = 1,
): String = "signal:" + hook + ":" + amount

@NativeName("signal_hook")
fun signal(
    hook: WorldHook,
    amount: Int = 1,
): String = "hook:" + hook.tag + ":" + amount

/** A jar callee typing its lambda's parameter through a generic signature the consumer never spells. */
fun <T> pick(
    value: T,
    fn: (T) -> String,
): String = fn(value)

/**
 * The questkit handle shape: a class whose `operator fun invoke` DEFINES it, invoked bare on a
 * member property of a [QuestModule] subclass (`briefing(hidden = true) { ... }`) — a property
 * READ followed by the class's own `invoke`, riding the emitted `__call`.
 */
class QuestDef(
    val name: String,
    val title: String,
) {
    var defined: String = ""

    operator fun invoke(
        optional: Boolean = false,
        failable: Boolean = false,
        hidden: Boolean = false,
        content: (() -> Unit)? = null,
    ): QuestDef {
        defined = name + ":" + optional + ":" + failable + ":" + hidden
        if (content != null) content()
        return this
    }
}

/** A classpath OBJECT whose member shares an inherited member's name — reached only by a member import. */
object Registry {
    fun objective(
        id: String,
        kind: Int,
        textToken: String,
    ): String = "registry:" + id + ":" + kind + ":" + textToken
}

/** A classpath EXTENSION overload set on the module type, reached bare through a subclass's own `this`. */
fun QuestModule.decorate(x: Int): String = "ext-int:" + x

fun QuestModule.decorate(s: String): String = "ext-str:" + s

/**
 * A classpath class whose UNCONTESTED members carry the standard library's names — the scope
 * functions', the collection surface's, the string surface's. Each is the program's own member,
 * called by its own name: the language lowering of the name applies only where the frontend bound
 * the call to the standard library's function.
 */
open class Scoped {
    fun let(n: Int): String = "let:" + n

    fun apply(tag: String): String = "apply:" + tag

    fun also(tag: String): String = "also:" + tag

    fun run(tag: String): String = "run:" + tag

    fun with(tag: String): String = "with:" + tag

    fun map(x: Int): String = "map:" + x

    fun first(): String = "first"

    fun remove(x: Int): String = "remove:" + x

    fun chain(): Scoped = this
}

/** The questkit voice: its `chooses` overloads are a classpath EXTENSION set, infix and dotted alike. */
class PlayerVoice {
    val log = mutableListOf<String>()
}

infix fun PlayerVoice.chooses(text: String): String {
    log.add("text:" + text)
    return "text"
}

infix fun PlayerVoice.chooses(text: () -> String): String {
    val t = text()
    log.add("fn:" + t)
    return "fn"
}

infix fun PlayerVoice.chooses(choice: Choice): String {
    log.add("row:" + choice.text)
    return "row"
}
