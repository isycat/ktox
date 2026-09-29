package conformance.collectioninterfaces.aniteratorissteppedbyhand

fun <T> firstTwo(items: Iterable<T>): String {
    val iterator = items.iterator()
    var out = ""
    while (iterator.hasNext() && out.length < 2) out += iterator.next()
    return out + iterator.hasNext()
}

fun probe(): String {
    val map = mapOf("a" to 1, "b" to 2, "c" to 3)
    val entries = map.iterator()
    val first = entries.next()
    return firstTwo(listOf(1, 2, 3)) + firstTwo(setOf("x")) + firstTwo(map.keys) + firstTwo(1..9) + first.key + first.value +
        entries.hasNext() + "abc".iterator().next()
}
