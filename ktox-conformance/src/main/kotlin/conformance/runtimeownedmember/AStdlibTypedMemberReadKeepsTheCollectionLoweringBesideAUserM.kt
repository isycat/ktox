package conformance.runtimeownedmember.astdlibtypedmemberreadkeepsthecollectionloweringbesideauserm

class List {
    fun isEmpty(): String = "user-list-empty"
}

class Shelf {
    fun containsKey(k: String): String = "shelf-" + k

    fun map(f: (Int) -> Int): String = "shelf-map"

    fun remove(k: String): String = "shelf-remove-" + k
}

class Bag {
    val units: kotlin.collections.List<Int> = listOf(1, 2)

    val tags: Map<String, Int> = mapOf("a" to 1)

    val seq: Sequence<Int> = sequenceOf(3, 4)

    val counts: HashMap<String, Int> = HashMap()

    init {
        counts["k"] = 5
    }
}

fun probe(): String {
    val make: () -> Bag = { Bag() }
    val bag = make()
    val shelf = Shelf()
    val empty = if (bag.units.isEmpty()) "empty" else "full"
    val has = if (bag.tags.containsKey("a")) "has" else "lacks"
    val doubled = bag.seq.map { it * 2 }.toList().joinToString(",")
    val removed = bag.counts.remove("k") ?: -1
    val again = bag.counts.remove("k") ?: -1
    return empty + " " + has + " " + doubled + " " + removed + " " + again + " " +
        shelf.containsKey("k") + " " + shelf.map { it } + " " + shelf.remove("z")
}
