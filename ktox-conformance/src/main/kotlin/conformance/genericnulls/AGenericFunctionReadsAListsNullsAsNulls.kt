package conformance.genericnulls.agenericfunctionreadsalistsnullsasnulls

// A function generic in its element type reads whatever the caller's list holds - a null included - as Kotlin does:
// walked, indexed, built into a list of its own, or handed to the standard library.
fun <T> countNulls(xs: List<T>): Int {
    var n = 0
    for (x in xs) if (x == null) n++
    return n
}

fun <T> firstOr(xs: List<T>, fallback: T): T = if (xs.isEmpty()) fallback else xs[0]

fun <T> pairUp(a: T, b: T): List<T> = listOf(a, b)

fun <T> describe(xs: Iterable<T>): String = xs.joinToString { if (it == null) "none" else it.toString() }

fun probe(): String {
    val withNulls: List<String?> = listOf(null, "a", null)
    return listOf(
        countNulls(withNulls),
        firstOr(withNulls, "z") == null,
        pairUp<String?>(null, "b").count { it == null },
        describe(withNulls),
        withNulls.mapNotNull { it?.uppercase() },
        listOf(1, null, 2).mapNotNullTo(mutableListOf()) { it?.times(10) },
        listOf(1, null).filterNotNullTo(mutableListOf(9)),
    ).joinToString("|")
}
