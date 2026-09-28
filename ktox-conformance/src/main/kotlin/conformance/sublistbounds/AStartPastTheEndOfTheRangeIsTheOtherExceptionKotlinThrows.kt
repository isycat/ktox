package conformance.sublistbounds.astartpasttheendoftherangeistheotherexceptionkotlinthrows

fun probe(): String {
    val xs = listOf(1, 2, 3)
    return try {
        "" + xs.subList(3, 1).size
    } catch (e: IllegalArgumentException) {
        "illegal"
    } catch (e: IndexOutOfBoundsException) {
        "outOfBounds"
    }
}
