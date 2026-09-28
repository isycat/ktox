package conformance.numericconstant.ananandtheinfinitiesarethelanguagesown

fun probe(): String {
    val nan = Double.NaN
    return "" + (nan != nan) + "," + (Double.POSITIVE_INFINITY > 0.0) +
        "," + (Double.NEGATIVE_INFINITY < 0.0) + "," + (1.0 / Double.POSITIVE_INFINITY == 0.0) +
        "," + (Float.POSITIVE_INFINITY > 0.0f)
}
