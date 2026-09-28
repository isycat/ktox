package conformance.floatprecision.afloataccumulatedinaloopkeepsfloatprecision

fun probe(): String {
    var total = 0.0f
    for (i in 1..10) total += 0.1f
    return "$total"
}
