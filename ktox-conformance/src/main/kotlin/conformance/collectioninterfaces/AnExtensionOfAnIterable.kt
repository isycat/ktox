package conformance.collectioninterfaces.anextensionofaniterable

fun <T> Iterable<T>.second(): T {
    var n = 0
    for (item in this) {
        if (n == 1) return item
        n += 1
    }
    throw NoSuchElementException("no second")
}

fun <T> Collection<T>.sizeTwice(): Int = size * 2

fun <T> MutableCollection<T>.addBoth(a: T, b: T): MutableCollection<T> {
    add(a)
    add(b)
    return this
}

fun <T> Set<T>.hasBoth(a: T, b: T): Boolean = a in this && contains(b)

fun <K, V> Map<K, V>.keysJoined(): String = keys.joinToString("+")

fun probe(): String {
    val map = mapOf("a" to 1, "b" to 2)
    return "" + listOf(1, 2, 3).second() + setOf("x", "y").second() + map.keys.second() + (1..3).second() +
        listOf(1).sizeTwice() + setOf(1, 2).sizeTwice() + map.values.sizeTwice() +
        mutableListOf(1).addBoth(1, 2) + mutableSetOf(1).addBoth(1, 2) +
        setOf(1, 2).hasBoth(1, 2) + setOf(1).hasBoth(1, 2) + map.keysJoined()
}
