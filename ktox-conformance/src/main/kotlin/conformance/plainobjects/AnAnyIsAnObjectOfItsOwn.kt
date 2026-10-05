package conformance.plainobjects.ananyisanobjectofitsown

// `Any()` makes an object of its own, the sentinel and lock idiom: equal only to itself, a key and an element like any
// other object, an Any, and never null.
private val MISSING = Any()

fun lookUp(
    values: Map<String, Any>,
    key: String,
): Any = values[key] ?: MISSING

fun probe(): String {
    val first = Any()
    val second = Any()
    val held: Any? = first
    val values = mapOf("a" to 1, "b" to first)
    val found = listOf(lookUp(values, "a") === MISSING, lookUp(values, "b") === first, lookUp(values, "z") === MISSING)
    val keyed = mapOf(first to "first", second to "second")
    return listOf(
        first == first,
        first == second,
        first === second,
        first.hashCode() == first.hashCode(),
        setOf(first, second, first).size,
        listOf(first, second).indexOf(second),
        keyed[first],
        keyed[second],
        held is Any,
        held != null,
        found,
    ).toString()
}
