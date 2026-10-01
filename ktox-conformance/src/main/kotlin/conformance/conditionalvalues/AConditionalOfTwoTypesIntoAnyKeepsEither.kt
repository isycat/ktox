package conformance.conditionalvalues.aconditionaloftwotypesintoanykeepseither

fun probe(): String {
    val layers = 2
    val held: Any = if (layers > 1) false else "x"
    val other: Any = if (layers > 5) false else "x"
    val number: Any? = if (layers > 1) 0 else null
    return "" + held + other + number
}
