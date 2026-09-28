package conformance.stringsurface.s021abcstartswithab

// "abc".startsWith("ab")
fun probe(): String =
    try {
        ("abc".startsWith("ab")).toString()
    } catch (e: Exception) {
        "threw"
    }
