package conformance.stringsurface.s108abclasttostring

// "abc".last().toString()
fun probe(): String =
    try {
        ("abc".last().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
