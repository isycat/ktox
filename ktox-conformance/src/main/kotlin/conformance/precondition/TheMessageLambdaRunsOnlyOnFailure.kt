package conformance.precondition.themessagelambdarunsonlyonfailure

var built = 0

fun expensive(): String {
    built += 1
    return "gone"
}

fun probe(): String {
    check(true) { expensive() }
    require(1 < 2) { expensive() }
    val caught =
        try {
            val missing: Int? = null
            requireNotNull(missing)
            "no throw"
        } catch (e: IllegalArgumentException) {
            e.message ?: "no message"
        }
    return "$built/$caught"
}
