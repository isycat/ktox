package conformance.stringsurface.s123aisletter

// 'a'.isLetter()
fun probe(): String =
    try {
        ('a'.isLetter()).toString()
    } catch (e: Exception) {
        "threw"
    }
