package conformance.stringsurface.s128aisletterordigit

// 'a'.isLetterOrDigit()
fun probe(): String =
    try {
        ('a'.isLetterOrDigit()).toString()
    } catch (e: Exception) {
        "threw"
    }
