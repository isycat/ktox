package conformance.constructorslotname.aparameterspelledliketherespellingkeepsitsownvalue2

data class D(val end: Int, val end_: Int)

fun probe(): String {
    val d = D(1, 2)
    return "" + d.end + "," + d.end_ + "|" + d.copy(end = 3) + "|" + d
}
