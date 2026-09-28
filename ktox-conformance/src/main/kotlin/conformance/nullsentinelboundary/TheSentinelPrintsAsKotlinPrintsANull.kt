package conformance.nullsentinelboundary.thesentinelprintsaskotlinprintsanull

fun probe(): String {
    val xs = listOf("a", null, "b")
    return "${xs[1]}|$xs"
}
