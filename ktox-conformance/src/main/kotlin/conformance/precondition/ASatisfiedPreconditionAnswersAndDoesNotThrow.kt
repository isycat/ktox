package conformance.precondition.asatisfiedpreconditionanswersanddoesnotthrow

fun probe(): String {
    val xs = listOf(1, 2, 3)
    require(xs.isNotEmpty()) { "empty" }
    return "" + xs.size
}
