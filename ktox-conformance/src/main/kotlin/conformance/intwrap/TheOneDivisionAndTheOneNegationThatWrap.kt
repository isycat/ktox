package conformance.intwrap.theonedivisionandtheonenegationthatwrap

fun probe(): String {
    val min = Int.MIN_VALUE
    val minus = -1
    return "${min / minus}|${-min}|${7 / 2}|${-7 / 2}"
}
