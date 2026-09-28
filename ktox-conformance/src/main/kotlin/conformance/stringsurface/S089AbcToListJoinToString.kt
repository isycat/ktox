package conformance.stringsurface.s089abctolistjointostring

// "abc".toList().joinToString("|")
fun probe(): String =
    try {
        ("abc".toList().joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
