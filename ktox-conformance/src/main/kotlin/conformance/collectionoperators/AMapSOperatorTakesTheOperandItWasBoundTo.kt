package conformance.collectionoperators.amapsoperatortakestheoperanditwasboundto

private val moves = mapOf(1 to 10, 2 to 20, 3 to 30)
private val names = mapOf("a" to 1, "b" to 2)

fun reassigned(): String {
    val pair = 4 to 40
    var kept = mapOf(1 to "a", 2 to "b")
    kept += 3 to "c"
    kept += pair.first to "d"
    kept -= 1
    kept += mapOf(1 to "z")
    kept += listOf(5 to "e", 6 to "f")
    kept -= listOf(5, 2)
    kept -= setOf(6)
    return "" + kept
}

fun probe(): String {
    val pair = 4 to 40
    val named = "c" to 3
    return "" + (moves + pair) + (moves + (1 to 11)) + (moves + mapOf(1 to 11, 5 to 50)) + (moves + listOf(1 to 12, 6 to 60)) +
        (moves - 1) + (moves - 9) + (moves - listOf(1, 2)) + (moves - setOf(3)) + (names + named) + (names - "a") +
        (names + mapOf("a" to 9)) + (names - listOf("a", "b")) + (emptyMap<Int, Int>() + pair) + (emptyMap<Int, Int>() - 1) +
        moves.plus(pair) + moves.minus(2) + moves.plus(mapOf(2 to 22)) + moves.minus(listOf(1, 3)) + reassigned()
}
