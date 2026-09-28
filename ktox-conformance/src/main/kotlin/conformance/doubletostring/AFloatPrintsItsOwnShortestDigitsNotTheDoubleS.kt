package conformance.doubletostring.afloatprintsitsownshortestdigitsnotthedoubles

fun probe(): String {
    val tenth = 0.1f
    val third = 1.0f / 3
    return "" + tenth + "," + third + "," + 1.0f
}
