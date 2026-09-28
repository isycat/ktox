package conformance.stringsurface.s087abcmaxornulltostring

// "abc".maxOrNull().toString()
fun probe(): String =
    try {
        ("abc".maxOrNull().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
