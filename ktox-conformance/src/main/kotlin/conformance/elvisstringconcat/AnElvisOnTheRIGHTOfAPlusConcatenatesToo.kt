package conformance.elvisstringconcat.anelvisontherightofaplusconcatenatestoo

fun probe(): String {
    val missing: String? = null
    val n = 7
    return n.toString() + (missing ?: "-")
}
