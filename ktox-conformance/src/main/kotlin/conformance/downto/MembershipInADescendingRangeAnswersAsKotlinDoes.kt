package conformance.downto.membershipinadescendingrangeanswersaskotlindoes

fun probe(): String {
    val inside = 3 in 5 downTo 1
    val below = 0 in 5 downTo 1
    val above = 6 in 5 downTo 1
    return "" + inside + "|" + below + "|" + above
}
