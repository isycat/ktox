package conformance.stringsurface.s107abcfirsttostring

// "abc".first().toString()
fun probe(): String =
    try {
        ("abc".first().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
