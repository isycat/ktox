package conformance.mapputoperations.putifabsentanswersthepreviousvalueandnullwhenitwrote

fun probe(): String {
    val m = mutableMapOf("a" to 1)
    val wrote = m.putIfAbsent("b", 2)
    val kept = m.putIfAbsent("a", 77)
    return "" + wrote + "|" + kept + "|" + m["a"] + "|" + m["b"] + "|" + m.size
}
