package conformance.sublistbounds.astartbeforethebeginningreportsthebadboundtoo

fun probe(): String {
    val xs = listOf(1, 2, 3)
    return try {
        "" + xs.subList(-1, 2).size
    } catch (e: IndexOutOfBoundsException) {
        "threw"
    }
}
