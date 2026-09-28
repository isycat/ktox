package conformance.floatprecision.afloataccumulatedinaloopkeepsfloatprecision2

fun accumulated(): String {
    var total = 0.0f
    for (i in 1..10) total += 0.1f
    return "$total"
}

fun probe(): String = accumulated()
