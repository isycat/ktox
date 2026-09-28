package conformance.languageshapes7.equalsandhashcodeoverridesassetelementsandmapkeysstructuralv

class Coord(val x: Int, val y: Int) {
    override fun equals(other: Any?): Boolean = other is Coord && other.x == x && other.y == y
    override fun hashCode(): Int = x * 31 + y
    override fun toString(): String = "(" + x + "," + y + ")"
}

fun probe(): String {
    val a = Coord(1, 2)
    val b = Coord(1, 2)
    val c = Coord(2, 1)
    val set = mutableSetOf(a, b, c)
    val map = mutableMapOf(a to "first")
    map[b] = "second"
    map[c] = "third"
    val visited = mutableSetOf<Coord>()
    val path = listOf(Coord(0, 0), Coord(0, 1), Coord(0, 0))
    var repeats = 0
    for (p in path) if (!visited.add(p)) repeats += 1
    return "" + (a == b) + (a === b) + (a != c) + "|" + set.size + map.size + map[Coord(1, 2)] + "|" + set.contains(Coord(2, 1)) + "|" + repeats + visited.size + "|" + listOf(a, c).indexOf(Coord(2, 1)) + a.hashCode() + "|" + set.sortedBy { it.x }
}
