package conformance.stringsurface.s106abcreversed

// "abc".reversed()
fun probe(): String =
    try {
        ("abc".reversed()).toString()
    } catch (e: Exception) {
        "threw"
    }
