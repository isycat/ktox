package conformance.nullelement.alistliteralkeepsitsnullelements

fun probe(): String {
    val xs = listOf("a", null, "b")
    return "${xs.size}|${xs.joinToString()}|${xs[1]}"
}
