package conformance.stringtonumber.awholenumberparsesandtrailingtextisrefusedaskotlinrefusesit

fun probe(): String {
    val good = "42".toInt()
    val refused =
        try {
            "12abc".toInt()
            "no"
        } catch (e: NumberFormatException) {
            "threw"
        }
    return "" + good + "," + refused + "," + "12abc".toIntOrNull() + "," + "42".toIntOrNull()
}
