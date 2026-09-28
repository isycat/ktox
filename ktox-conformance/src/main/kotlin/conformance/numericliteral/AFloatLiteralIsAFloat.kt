package conformance.numericliteral.afloatliteralisafloat

fun probe(): String {
    var f = 0.1f
    f = f * 3
    val g = 1f
    return "" + (f == 0.3f) + "," + (g / 2 == 0.5f)
}
