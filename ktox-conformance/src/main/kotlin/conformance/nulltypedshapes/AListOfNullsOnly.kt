package conformance.nulltypedshapes.alistofnullsonly

fun probe(): String {
    val xs = listOf(null, null)
    return xs.toString() + "|" + xs.size + "|" + (xs[0] == null)
}
