package conformance.numericliteral.alongaccumulatordeclaredfromaliteralholdslongs

fun probe(): String {
    var s = 0L
    s += 3000000000L
    s += 1
    return "" + s
}
