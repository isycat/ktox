package conformance.stringsurface.s002abctostring

// "abc"[1].toString()
fun probe(): String =
    try {
        ("abc"[1].toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
