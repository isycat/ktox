package conformance.floatprecision.tofloatnarrowsadouble2

fun narrowed(): String {
    val wide = 1.0 / 3
    val narrow = wide.toFloat()
    return "$narrow,${narrow * 3}"
}

fun probe(): String = narrowed()
