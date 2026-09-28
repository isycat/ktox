package conformance.stringsurface.s022abccontainsb

// "abc".contains("b")
fun probe(): String =
    try {
        ("abc".contains("b")).toString()
    } catch (e: Exception) {
        "threw"
    }
