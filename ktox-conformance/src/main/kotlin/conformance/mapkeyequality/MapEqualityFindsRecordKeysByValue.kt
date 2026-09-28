package conformance.mapkeyequality.mapequalityfindsrecordkeysbyvalue

data class P(val a: Int)

fun probe(): String {
    val same = mapOf(P(1) to "x") == mapOf(P(1) to "x")
    val differentKey = mapOf(P(1) to "x") == mapOf(P(2) to "x")
    val differentValue = mapOf(P(1) to "x") == mapOf(P(1) to "y")
    return "$same/$differentKey/$differentValue"
}
