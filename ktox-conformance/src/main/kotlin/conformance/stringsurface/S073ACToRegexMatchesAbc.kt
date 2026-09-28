package conformance.stringsurface.s073actoregexmatchesabc

// "a.c".toRegex().matches("abc")
fun probe(): String =
    try {
        ("a.c".toRegex().matches("abc")).toString()
    } catch (e: Exception) {
        "threw"
    }
