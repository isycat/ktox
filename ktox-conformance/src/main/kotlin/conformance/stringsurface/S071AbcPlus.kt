package conformance.stringsurface.s071abcplus

// "abc".plus(1)
fun probe(): String =
    try {
        ("abc".plus(1)).toString()
    } catch (e: Exception) {
        "threw"
    }
