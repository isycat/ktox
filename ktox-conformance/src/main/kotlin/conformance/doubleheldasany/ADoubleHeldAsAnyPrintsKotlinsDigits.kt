package conformance.doubleheldasany.adoubleheldasanyprintskotlinsdigits

// A Double held as Any - in a list of Any, a template of an Any, an Any's toString - prints the digits Kotlin prints:
// the shortest that read back as it, an exponent where Kotlin writes one, and Kotlin's names for the infinities and NaN.
fun describe(v: Any): String = "<$v>"

fun probe(): String {
    val values: List<Any> = listOf(7.0 / 3, 0.1 + 0.2, -1.0 / 3, 1e-5, 1.5e300, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN)
    return values.joinToString(" ") + " " + values.map { describe(it) } + " " + ((2.0 / 3) as Any).toString()
}
