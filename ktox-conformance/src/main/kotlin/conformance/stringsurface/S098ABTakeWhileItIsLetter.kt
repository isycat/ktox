package conformance.stringsurface.s098abtakewhileitisletter

// "a1b".takeWhile { it.isLetter() }
fun probe(): String =
    try {
        ("a1b".takeWhile { it.isLetter() }).toString()
    } catch (e: Exception) {
        "threw"
    }
