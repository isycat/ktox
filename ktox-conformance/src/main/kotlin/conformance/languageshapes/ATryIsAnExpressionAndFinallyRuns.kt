package conformance.languageshapes.atryisanexpressionandfinallyruns

fun probe(): String {
    var trace = ""
    val v =
        try {
            trace += "t"
            "5".toInt()
        } catch (e: NumberFormatException) {
            trace += "c"
            -1
        } finally {
            trace += "f"
        }
    val w =
        try {
            "x".toInt()
        } catch (e: NumberFormatException) {
            -1
        } finally {
            trace += "g"
        }
    return "" + v + "|" + w + "|" + trace
}
