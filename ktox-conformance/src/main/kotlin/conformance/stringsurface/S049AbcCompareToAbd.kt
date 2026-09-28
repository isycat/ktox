package conformance.stringsurface.s049abccomparetoabd

// "abc".compareTo("abd")
fun probe(): String =
    try {
        ("abc".compareTo("abd")).toString()
    } catch (e: Exception) {
        "threw"
    }
