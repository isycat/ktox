package conformance.precondition.satisfiedpreconditionspassandthenotnulltwinsreturnthevalue

fun probe(): String {
    require(3 > 0)
    check(listOf(1).isNotEmpty())
    val v: Int? = 7
    val got = requireNotNull(v)
    checkNotNull(v) { "never built" }
    return "$got/ok"
}
