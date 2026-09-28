package conformance.integerdivisionshapes.anotnullassertionkeepsitsintegerness

fun probe(): String {
    val x: Int? = 7
    return (x!! / 2).toString()
}
