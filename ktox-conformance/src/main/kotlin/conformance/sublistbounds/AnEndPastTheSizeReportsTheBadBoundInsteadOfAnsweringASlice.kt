package conformance.sublistbounds.anendpastthesizereportsthebadboundinsteadofansweringaslice

fun probe(): String {
    val xs = listOf(1, 2, 3)
    return try {
        "" + xs.subList(0, 9).size
    } catch (e: IndexOutOfBoundsException) {
        "threw"
    }
}
