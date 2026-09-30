package conformance.sortedcollections.asortedsetstayssortedasitgrows

class Rank(val n: Int) : Comparable<Rank> {
    override fun compareTo(other: Rank): Int = n.compareTo(other.n)

    override fun toString(): String = "r$n"
}

fun grown(): MutableSet<Int> {
    val s = sortedSetOf(3, 1, 2)
    s.add(0)
    s.add(5)
    val again = s.add(2)
    s.remove(3)
    s.addAll(listOf(9, 4))
    return if (again) sortedSetOf(-1) else s
}

fun probe(): String {
    val s = grown()
    val empty = sortedSetOf<Int>()
    empty.add(2)
    empty.add(1)
    val byLength = listOf("ccc", "a", "bb").toSortedSet(compareBy { it.length })
    byLength.add("dddd")
    byLength.add("z")
    val descending = sortedSetOf(compareByDescending<Int> { it }, 1, 3, 2)
    descending.add(4)
    val ranks = listOf(Rank(3), Rank(1), Rank(2)).toSortedSet()
    ranks.add(Rank(0))
    val plussed = sortedSetOf(3, 1) + 0
    val minused = sortedSetOf(3, 1, 2) - 1
    val strings = listOf("b", "c", "a").toSortedSet()
    val any: Any = s
    return "" + s + s.size + s.first() + s.last() + (4 in s) + (3 in s) + s.joinToString("|") +
        empty + byLength + descending + ranks + plussed + minused + strings + (any is Set<*>) +
        s.toList() + s.map { it * 2 } + s.filter { it > 2 } + sortedSetOf(2, 2, 1).size +
        s.toMutableSet().also { it.add(-5) } + s.toSortedSet(compareByDescending { it })
}
