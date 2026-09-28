package conformance.emptyrange.arangethatendsbeforeitstartsyieldsnothing

fun probe(): String {
    val empty = (3..1).map { it }
    val emptySum = (3..1).sumOf { it }
    val untilEmpty = (1 until 1).map { it }
    val full = (1..3).map { it }
    return "" + empty.size + "|" + emptySum + "|" + untilEmpty.size + "|" + full.size + "|" +
        full.joinToString(",")
}
