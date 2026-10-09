package conformance.operatorcalls.plusandminusspelledascallsanswertheoperators

// `plus`, `minus`, `plusElement` and `minusElement` written as calls answer what the operators answer: a list keeps
// duplicates and loses the first equal element, a set holds each value once, a map takes a pair or loses a key, and a
// collection operand adds or removes every element it holds. A data class element matches by its own equality.
data class P(val x: Int)

fun probe(): String {
    val xs = listOf(1, 2, 3, 2)
    val set = setOf(1, 2, 3)
    val map = mapOf("a" to 1, "b" to 2)
    val ps = listOf(P(1), P(2), P(1))
    return listOf(
        xs.plus(4),
        xs.plus(listOf(5, 6)),
        xs.plusElement(2),
        xs.minus(2),
        xs.minus(listOf(2, 3)),
        xs.minusElement(9),
        set.plus(2),
        set.plus(listOf(3, 4)),
        set.minus(1),
        set.minus(setOf(2, 9)),
        map.plus("c" to 3),
        map.plus(mapOf("a" to 10)),
        map.plus(listOf("d" to 4)),
        map.minus("a"),
        map.minus(listOf("a", "b")),
        ps.minus(P(1)),
        ps.plus(P(3)).size,
        xs,
    ).joinToString("|")
}
