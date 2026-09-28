package conformance.elementequality.mutablesetaddallneverdoubleinsertsscalars

fun probe(): String {
    val s = mutableSetOf<Int>()
    s.add(1)
    s.addAll(listOf(1, 2))
    return s.size.toString()
}
