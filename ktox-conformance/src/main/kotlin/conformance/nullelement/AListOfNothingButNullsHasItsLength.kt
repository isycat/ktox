package conformance.nullelement.alistofnothingbutnullshasitslength

fun probe(): String {
    val xs = listOf<String?>(null, null, null)
    return "${xs.size}|${xs.isEmpty()}"
}
