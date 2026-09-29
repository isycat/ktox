package conformance.mapmembership.amapkeyedbycountingnumbersisamap

private val moves = mapOf(1 to 10, 2 to 20, 3 to 30)

fun <K, V> held(map: Map<K, V>, key: K): Boolean = key in map

fun probe(): String {
    var kept = mapOf(1 to "a", 2 to "b")
    kept += 3 to "c"
    kept -= 1
    kept += mapOf(4 to "d")
    val changed = mutableMapOf(1 to 1, 2 to 2)
    changed += 3 to 3
    changed -= 2
    val any: Any = moves
    return "" + (moves + (4 to 40)) + (moves - 1) + (moves - listOf(1, 2)) + (moves + mapOf(1 to 11)) + kept + changed +
        moves.size + moves.isEmpty() + moves.keys + moves.values + moves.entries.map { it.key + it.value } +
        held(moves, 10) + held(moves, 1) + held(mapOf("a" to 1), "a") + (any is Map<*, *>) + (any is List<*>) + moves +
        moves.filter { it.key > 1 } + moves.map { it.key * it.value } + moves.count() + moves.any { it.key == 30 } +
        moves.toList() + moves.getOrElse(10) { -1 } + moves[10] + moves.getValue(2) + (moves == mapOf(1 to 10, 2 to 20, 3 to 30))
}
