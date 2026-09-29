package conformance.collectioninterfaces.acollectionanswersitssizewhateveritis

fun <T> describe(items: Collection<T>, probe: T): String =
    "" + items.size + items.isEmpty() + items.isNotEmpty() + items.contains(probe) + (probe in items)

fun probe(): String {
    val map = mapOf("a" to 1, "b" to 2)
    return describe(listOf(1, 2, 3), 2) + describe(setOf("a"), "b") + describe(map.keys, "a") + describe(map.values, 2) +
        describe(emptyList<Int>(), 1) + describe(emptySet<Int>(), 1) + describe(mutableSetOf(1, 2), 2)
}
