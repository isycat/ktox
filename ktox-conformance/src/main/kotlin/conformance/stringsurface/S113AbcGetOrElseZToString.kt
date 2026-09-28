package conformance.stringsurface.s113abcgetorelseztostring

// "abc".getOrElse(9) { 'z' }.toString()
fun probe(): String =
    try {
        ("abc".getOrElse(9) { 'z' }.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
