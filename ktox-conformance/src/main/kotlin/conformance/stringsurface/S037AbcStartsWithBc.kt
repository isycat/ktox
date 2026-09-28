package conformance.stringsurface.s037abcstartswithbc

// "abc".startsWith("bc", 1)
fun probe(): String =
    try {
        ("abc".startsWith("bc", 1)).toString()
    } catch (e: Exception) {
        "threw"
    }
