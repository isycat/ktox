package conformance.stringsurface.s051abchashcode

// "abc".hashCode()
fun probe(): String =
    try {
        ("abc".hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }
