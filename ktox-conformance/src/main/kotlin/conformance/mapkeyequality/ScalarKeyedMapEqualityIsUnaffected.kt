package conformance.mapkeyequality.scalarkeyedmapequalityisunaffected

fun probe(): String {
    val same = mapOf("a" to 1) == mapOf("a" to 1)
    val differs = mapOf("a" to 1) == mapOf("b" to 1)
    return "$same/$differs"
}
