package conformance.companionrequires.afilereadsdoubleconstantswithoutanimport

// A file that reads the Double constants - the infinities, NaN, the largest Double - with no kotlin.math import has
// what it reads, as in Kotlin, whatever else the program loads.
fun probe(): String {
    val values = listOf(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN, Double.MAX_VALUE)
    return values.joinToString(" ") + " " + (1.0 / 0 == Double.POSITIVE_INFINITY) + " " + Double.NaN.isNaN()
}
