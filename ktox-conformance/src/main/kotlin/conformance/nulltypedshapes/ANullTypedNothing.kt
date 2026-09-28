package conformance.nulltypedshapes.anulltypednothing

fun probe(): String {
    val n: Nothing? = null
    val s: String? = n
    return "" + (s == null) + "|" + n + "|" + (n == null)
}
