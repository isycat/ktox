package conformance.floatprecision.tofloatnarrowsadouble

fun probe(): String {
    val wide = 1.0 / 3
    val narrow = wide.toFloat()
    return "$narrow,${narrow * 3}"
}
