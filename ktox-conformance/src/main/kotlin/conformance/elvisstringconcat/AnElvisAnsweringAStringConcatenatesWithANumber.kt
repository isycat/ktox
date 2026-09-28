package conformance.elvisstringconcat.anelvisansweringastringconcatenateswithanumber

fun probe(): String {
    val missing: String? = null
    val there: String? = "yes"
    val n = 2
    return (missing ?: "-") + n + ((there ?: "-") + n)
}
