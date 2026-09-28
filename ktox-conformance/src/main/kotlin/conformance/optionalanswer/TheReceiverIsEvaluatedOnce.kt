package conformance.optionalanswer.thereceiverisevaluatedonce

var calls = 0

fun values(): List<Int> {
    calls += 1
    return listOf(4, 9, 2)
}

fun probe(): String {
    val first = values().firstOrNull()
    return "$first,$calls"
}
