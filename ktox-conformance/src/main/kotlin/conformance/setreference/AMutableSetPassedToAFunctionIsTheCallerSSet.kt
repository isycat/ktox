package conformance.setreference.amutablesetpassedtoafunctionisthecallersset

fun addTwice(s: MutableSet<Int>): Boolean {
    s.add(1)
    return s.add(1)
}

fun probe(): String {
    val s = mutableSetOf<Int>()
    val again = addTwice(s)
    return "" + s.size + "|" + again
}
