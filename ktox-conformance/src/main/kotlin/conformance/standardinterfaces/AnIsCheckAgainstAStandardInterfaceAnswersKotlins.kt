package conformance.standardinterfaces.anischeckagainstastandardinterfaceanswerskotlins

// `is` against Kotlin's own interfaces answers by what the value is: a sequence, a list, a set, a string, a builder, a
// number, a program's own class implementing one of them, a pair - in an `is` expression and in a when branch alike.
class Bag : Iterable<Int> {
    override fun iterator(): Iterator<Int> = listOf(1, 2).iterator()
}

class Name(val s: String) : Comparable<Name> {
    override fun compareTo(other: Name): Int = s.compareTo(other.s)
}

class Countdown(private var at: Int) : Iterator<Int> {
    override fun hasNext(): Boolean = at > 0

    override fun next(): Int = at--
}

fun kind(x: Any): String =
    when (x) {
        is Sequence<*> -> "seq"
        is CharSequence -> "chars"
        is Iterable<*> -> "iter"
        is Iterator<*> -> "it"
        is Comparable<*> -> "cmp"
        else -> "other"
    }

fun probe(): String {
    val values: List<Any> =
        listOf(sequenceOf(1), listOf(1), setOf(1), "s", StringBuilder("b"), Bag(), Name("n"), 5, 2.5, true, Countdown(1), Pair(1, 2))
    val checks: List<Any> = listOf(listOf(1), sequenceOf(1), Bag(), "x", 3)
    return values.joinToString(",") { kind(it) } + " " +
        checks.map { listOf(it is Sequence<*>, it is Iterable<*>, it is Comparable<*>, it is CharSequence) }
}
