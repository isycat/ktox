package conformance.exceptiontyping.afailedparsethrowsanillegalargumentexception

// What a failed parse throws is a NumberFormatException, which Kotlin's hierarchy makes an IllegalArgumentException:
// a clause naming that takes it, with the message the parse gave.
fun probe(): String {
    val caught = mutableListOf<String>()
    for (text in listOf("x", "1.5", "")) {
        try {
            text.toInt()
        } catch (e: IllegalArgumentException) {
            caught += "int:${e.message}"
        }
    }
    try {
        "y".toLong()
    } catch (e: IllegalArgumentException) {
        caught += "long"
    }
    try {
        "z".toDouble()
    } catch (e: IllegalArgumentException) {
        caught += "double"
    }
    return caught.joinToString("|")
}
