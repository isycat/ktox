package conformance.primitivearray.alongarraypassedtoafunctionkeepsavaluepasttheintrange

fun total(xs: LongArray): Long {
    var s: Long = 0
    for (x in xs) s += x
    return s
}

fun probe(): String = "" + total(longArrayOf(3000000000L, 1L))
