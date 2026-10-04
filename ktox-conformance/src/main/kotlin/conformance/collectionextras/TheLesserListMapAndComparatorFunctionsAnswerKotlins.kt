package conformance.collectionextras.thelesserlistmapandcomparatorfunctionsanswerkotlins

data class P(val x: Int)

// A list's plusElement, a map's flatMap, toMutableMap, putAll of pairs and plus, a seeded shuffle, Pair and Triple
// equals, a Comparator built from a lambda, constrainOnce and toCollection answer what Kotlin answers.
fun probe(): String {
    val map = mapOf("a" to 1, "b" to 2)
    val mutable = map.toMutableMap()
    mutable["c"] = 3
    mutable.putAll(listOf("d" to 4, "a" to 9))
    val shuffled = mutableListOf(1, 2, 3, 4, 5).also { it.shuffle(kotlin.random.Random(42)) }
    val byLength = Comparator<String> { a, b -> a.length - b.length }
    return listOf(
        listOf(1, 2).plusElement(3),
        map.flatMap { (k, v) -> List(v) { k } },
        mutable,
        map + ("z" to 26),
        map + listOf("y" to 25),
        shuffled,
        (1 to 2).equals(1 to 2),
        Triple(1, "a", P(1)).equals(Triple(1, "a", P(1))),
        listOf("ccc", "a", "bb").sortedWith(byLength),
        byLength.compare("aa", "b"),
        listOf(3, 1, 2).sortedWith(Comparator { a, b -> b - a }),
        sequenceOf(1, 2).constrainOnce().toList(),
        listOf(1, 2, 3).toCollection(mutableSetOf(0)),
        listOf(1, 2, 3).sumOf { it * 2 },
    ).joinToString("|")
}
