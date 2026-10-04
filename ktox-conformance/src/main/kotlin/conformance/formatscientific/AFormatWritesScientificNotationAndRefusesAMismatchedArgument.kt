package conformance.formatscientific.aformatwritesscientificnotationandrefusesamismatchedargument

// A format writes a number in scientific notation for %e and %E, and for %g where the rounded number's size asks for
// it, keeping the digits its precision names; an argument its conversion cannot take is an IllegalArgumentException.
fun refused(spec: String, value: Any?): String =
    try {
        spec.format(value)
    } catch (e: IllegalArgumentException) {
        "refused"
    }

fun probe(): String =
    listOf(
        "%e".format(12345.678),
        "%.2e".format(0.000123),
        "%E".format(-6.02e23),
        "%.0e".format(5.0),
        "%e".format(0.0),
        "%.3e".format(9.9996),
        "%g".format(1234567.0),
        "%g".format(0.00001234),
        "%g".format(123.0),
        "%.3g".format(98765.0),
        "%G".format(1e-10),
        "%10.2e|".format(3.14159),
        "%-12.1e|".format(-2.5),
        "%+e".format(1.0),
        "%e".format(1.0f),
        refused("%d", "seven"),
        refused("%c", 2.5),
    ).joinToString(" ")
