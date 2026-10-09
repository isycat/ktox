package conformance.leadingvarargspread.aspreadamongaleadingvarargsargumentskeepsitselements

// A vararg that is not the last parameter takes its arguments packed as one array; a `*spread` among them contributes
// its ELEMENTS, in place, beside the ones written out - not the array itself as one element.
fun tag(vararg xs: Int, sep: String = ","): String = xs.joinToString(sep)

class Picker {
    fun chooses(vararg options: String, tail: String): String = options.joinToString("|") + "|" + tail + options.size
}

fun probe(): String {
    val more = intArrayOf(2, 3)
    val names = arrayOf("b", "c")
    return listOf(
        tag(1, *more, sep = "-"),
        tag(*more, 4, sep = "+"),
        tag(*more, *more),
        tag(0, *intArrayOf(), 9, sep = ""),
        Picker().chooses("a", *names, tail = "!"),
        Picker().chooses(*names, *arrayOf("d"), tail = "?"),
    ).joinToString(" ")
}
