package conformance.stringsurface.s110abcfirstornulltostring

// "abc".firstOrNull()?.toString()
fun probe(): String =
    try {
        ("abc".firstOrNull()?.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
