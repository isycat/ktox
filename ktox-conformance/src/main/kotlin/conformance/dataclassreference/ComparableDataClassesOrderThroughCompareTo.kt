package conformance.dataclassreference.comparabledataclassesorderthroughcompareto

data class Score(val value: Int) {
    operator fun compareTo(other: Score): Int = value - other.value
}
fun probe(): String {
    val lo = Score(1)
    val hi = Score(5)
    return "${lo < hi},${hi <= lo},${hi > lo}"
}
