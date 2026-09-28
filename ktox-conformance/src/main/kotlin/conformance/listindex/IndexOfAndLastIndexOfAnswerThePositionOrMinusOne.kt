package conformance.listindex.indexofandlastindexofanswerthepositionorminusone

fun probe(): String {
    val xs = listOf(10, 20, 30, 20)
    val first = xs.indexOf(20)
    val last = xs.lastIndexOf(20)
    val missing = xs.indexOf(99)
    return "" + first + "|" + last + "|" + missing
}
