package conformance.precondition.requirenotnullanswersthevalueunwrapped

fun probe(): String {
    val xs = listOf(1, 2, 3)
    val first: Int = requireNotNull(xs.firstOrNull()) { "none" }
    return "" + first
}
