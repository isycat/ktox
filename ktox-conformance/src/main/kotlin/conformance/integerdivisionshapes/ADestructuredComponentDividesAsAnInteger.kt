package conformance.integerdivisionshapes.adestructuredcomponentdividesasaninteger

fun probe(): String {
    val pair = 7 to 2
    val (a, b) = pair
    return (a / b).toString()
}
