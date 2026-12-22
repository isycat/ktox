package overloadlib2

/**
 * A COMPILED library carrying NO `@file:KtoxLibrarySource` marker — the shape a shared module
 * built with `treatAllAsLibrarySource = true` has (roshandatingsim's questkit): its facade class
 * carries the compiler's own `@Metadata` and nothing of ktox's. A consumer transpiled against the
 * jar alone routes every call and every read by the descriptors the frontend hands back, never by
 * a marker on the library's source file.
 *
 * The library's own emitted output is produced from this same file by the test, so both sides of
 * the contract come from one declaration.
 */
class SpeakerRef(
    val name: String,
)

class Step(
    val speaker: String,
    val text: String,
) {
    var clip: String = ""
    var extra: Int = 0
}

/** The dialog line: an infix extension beside a lambda overload — the two emit under suffixes. */
infix fun SpeakerRef.says(text: String): Step = Step(name, text)

infix fun SpeakerRef.says(text: () -> String): Step = Step(name, text())

/** A step decoration: an extension on the result of another extension, chained. */
infix fun Step.sound(clip: String): Step {
    this.clip = clip
    return this
}

infix fun Step.sound(clip: Int): Step {
    extra = clip
    return this
}

class PlayerVoice2 {
    val log = mutableListOf<String>()
}

class Row(
    val text: String,
) {
    var signal: String = ""
}

infix fun PlayerVoice2.chooses(text: String): Row {
    log.add("text:" + text)
    return Row(text)
}

infix fun PlayerVoice2.chooses(text: () -> String): Row {
    val t = text()
    log.add("fn:" + t)
    return Row(t)
}

infix fun Row.signals(hook: String): Row {
    signal = hook
    return this
}

infix fun Row.signals(hook: Int): Row {
    signal = "n" + hook
    return this
}

class Choice(
    val label: String,
    val target: String,
) {
    var shown: Boolean = true
    var completes: String = ""
}

/** A String-receiver extension: its free face is each language's own prefix (`string_goesTo`). */
fun String.goesTo(target: String): Choice = Choice(this, target)

fun Choice.showWhen(visible: Boolean): Choice {
    shown = visible
    return this
}

infix fun Choice.completes(quest: QuestDef2): Choice {
    completes = quest.name
    return this
}

/** Getter-backed properties: the library emits an ACCESSOR for each, and every read goes through it. */
class QuestDef2(
    val name: String,
) {
    var done: Boolean = false
    val isResolved: Boolean get() = done
    val label: String get() = "quest:" + name
}

class SequenceScope(
    val player: PlayerVoice2,
) {
    val speaker: SpeakerRef get() = SpeakerRef("wisp")

    /** A plain field beside the accessors: read as the field it is. */
    val counter: Int = 3
}

/** A receiver-lambda entry point: the block's bare names bind to the scope's members. */
fun sequence(
    scope: SequenceScope,
    block: SequenceScope.() -> Step,
): Step = scope.block()

/** The questkit sequence: an id computed from another member, read through its accessor. */
class Sequence(
    val promptId: String,
) {
    val id: String get() = promptId

    fun describe(): String = "seq:" + id
}

class SpeakerScope(
    val name: String,
) {
    val greetPrompt: String get() = "greet:" + name
}

object QuestKit2 {
    val quests: List<String> get() = listOf("grove", "fountain")
    val stamp: String = "kit"
}

/** A library interface a consumer class implements; the library tests the membership. */
interface Hook {
    fun fire(): String
}

fun runHook(h: Hook): String = h.fire()

fun isHook(x: Any): Boolean = x is Hook

/** An extension `operator fun invoke` on a library class, called through a local. */
class Voice2(
    val n: String,
)

operator fun Voice2.invoke(x: Int): String = "voice:" + n + ":" + x

/** An interface whose `operator fun invoke` a consumer overrides without repeating the keyword. */
interface Handler {
    operator fun invoke(x: Int): String
}

fun callHandler(h: Handler): String = h(7)

/** An extension PROPERTY, one on a class and one on a String: read through the getter the library emitted. */
val SpeakerRef.shout: String get() = name + "!"

val String.quoted: String get() = "<" + this + ">"

/** Function-typed properties, a stored one and a constructor's: a call of either is the value's. */
class Buttons(
    val onPress: (Int) -> String,
) {
    val label: (String) -> String = { "label:" + it }
}

/** A class whose property is a value with an extension `invoke`. */
class Booth(
    val voice: Voice2,
)

/** A generic class with an extension on it. */
class Crate<T>(
    val item: T,
)

fun <T> Crate<T>.opened(): String = "open:" + item

infix fun <T> Crate<T>.with2(other: T): String = "with:" + item + other
