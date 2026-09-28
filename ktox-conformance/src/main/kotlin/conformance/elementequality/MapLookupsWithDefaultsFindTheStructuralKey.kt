package conformance.elementequality.maplookupswithdefaultsfindthestructuralkey

data class P(val a: Int)

fun missing(m: Map<P, Int>): String {
    try {
        return m.getValue(P(2)).toString()
    } catch (e: Exception) {
        return "threw"
    }
}

fun probe(): String {
    val m = mapOf(P(1) to 7)
    val orDefault = m.getOrDefault(P(1), 0)
    val orElse = m.getOrElse(P(1)) { 0 }
    val value = m.getValue(P(1))
    return "$orDefault/$orElse/$value/${missing(m)}"
}
