package conformance.entrytypeargs.anentryisatypeargumentkotlininfers

// A map's entry is a type Kotlin infers for a generic function's type parameter: the first of a list of them, one
// repeated.
fun <T> firstOf(items: List<T>): T = items[0]

fun <T> twice(item: T): List<T> = listOf(item, item)

fun probe(): String {
    val m = mapOf("a" to 1, "b" to 2)
    val first = firstOf(m.entries.toList())
    val pair = twice(m.entries.last())
    return listOf(
        "${first.key}=${first.value}",
        pair.joinToString { "${it.key}:${it.value}" },
    ).joinToString("\n")
}
