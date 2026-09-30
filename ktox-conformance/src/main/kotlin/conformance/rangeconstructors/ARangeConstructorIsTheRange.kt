package conformance.rangeconstructors.arangeconstructoristherange

fun span(from: Int, to: Int): IntRange = IntRange(from, to)

fun probe(): String {
    val ints = IntRange(1, 3).toList()
    val empty = IntRange(3, 1).isEmpty()
    val longs = LongRange(5L, 7L).sum()
    val chars = CharRange('a', 'c').joinToString("")
    val held = span(2, 4)
    var walked = ""
    for (i in IntRange(0, 2)) walked += i
    val contained = 3 in IntRange(1, 5)
    return "" + ints + empty + longs + chars + held + held.last + walked + contained + IntRange(1, 2).count()
}
