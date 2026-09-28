package conformance.elementequality.mutablesetplusassignofacollectionneverdoubleinsertsscalars

fun probe(): String {
    val s = mutableSetOf(1)
    s += listOf(1, 2)
    return s.size.toString()
}
