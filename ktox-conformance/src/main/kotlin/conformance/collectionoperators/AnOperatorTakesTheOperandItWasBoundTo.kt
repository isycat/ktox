package conformance.collectionoperators.anoperatortakestheoperanditwasboundto

private val xs = listOf(3, 1, 2)
private val m = mapOf("a" to 1, "b" to 2)
private val nested = listOf(listOf(1), listOf(2))

fun reassigned(): String {
    var held = listOf(1, 2)
    held += setOf(3)
    held -= setOf(1)
    held += 4
    held -= 2
    var lists = listOf(listOf(1))
    lists += listOf(listOf(2))
    lists = lists.plusElement(listOf(5, 6))
    var keyed = mapOf("a" to 1, "b" to 2, "c" to 3)
    keyed -= "a"
    keyed -= listOf("b")
    return "" + held + lists + keyed
}

fun changed(): String {
    val list = mutableListOf(3, 1, 2)
    list -= setOf(1)
    list += setOf(7, 8)
    return "" + list
}

fun probe(): String =
    "" + (xs - setOf(3)) + (xs + setOf(4, 5)) + (xs - setOf(9)) + (m - setOf("a")) + (xs - mutableSetOf(1, 2)) +
        (listOf(setOf(1), setOf(2)) + setOf(3)) + (listOf(setOf(1), setOf(2)) - setOf(1)) +
        (nested + listOf(3)) + (nested + listOf(listOf(3))) + (nested - listOf(1)) + nested.plusElement(listOf(4)) +
        xs.plus(listOf(7)) + xs.minus(setOf(1)) + xs.minusElement(1) + (emptyList<Int>() - 1) +
        (arrayOf(1, 2) + 3).toList() + (intArrayOf(3, 1, 2) + 4).toList() + (intArrayOf(1) + intArrayOf(2)).toList() +
        changed() + reassigned()
