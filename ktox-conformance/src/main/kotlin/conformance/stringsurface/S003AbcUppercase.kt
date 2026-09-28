package conformance.stringsurface.s003abcuppercase

// "abc".uppercase()
fun probe(): String =
    try {
        ("abc".uppercase()).toString()
    } catch (e: Exception) {
        "threw"
    }
