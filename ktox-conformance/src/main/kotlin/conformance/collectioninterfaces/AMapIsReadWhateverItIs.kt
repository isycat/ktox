package conformance.collectioninterfaces.amapisreadwhateveritis

fun <K, V> describe(map: Map<K, V>, key: K): String =
    "" + map.size + map.isEmpty() + map.containsKey(key) + (key in map) + map[key] + map.get(key) + map.keys + map.values +
        map.entries.map { it.key.toString() + "=" + it.value }

fun <K, V> store(map: MutableMap<K, V>, key: K, value: V): String {
    val before = map.put(key, value)
    map[key] = value
    val removed = map.remove(key)
    return "" + before + removed + map
}

fun probe(): String =
    describe(mapOf("a" to 1), "a") + describe(mapOf(1 to "x", 2 to "y"), 3) + describe(emptyMap<String, Int>(), "z") +
        store(mutableMapOf("a" to 1), "a", 5) + store(mutableMapOf<Int, String>(), 1, "one") + store(hashMapOf(1 to 2), 3, 4)
