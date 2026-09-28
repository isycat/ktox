package conformance.stringsurface.s099abdropwhileitisletter

// "a1b".dropWhile { it.isLetter() }
fun probe(): String =
    try {
        ("a1b".dropWhile { it.isLetter() }).toString()
    } catch (e: Exception) {
        "threw"
    }
