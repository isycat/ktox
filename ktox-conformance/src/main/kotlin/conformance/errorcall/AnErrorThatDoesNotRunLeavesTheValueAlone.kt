package conformance.errorcall.anerrorthatdoesnotrunleavesthevaluealone

fun probe(): String {
    val xs = listOf(1, 2, 3)
    return try {
        if (xs.isEmpty()) error("empty")
        "" + xs.size
    } catch (e: IllegalStateException) {
        "ise"
    }
}
