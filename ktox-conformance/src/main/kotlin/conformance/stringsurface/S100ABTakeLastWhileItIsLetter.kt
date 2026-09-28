package conformance.stringsurface.s100abtakelastwhileitisletter

// "a1b".takeLastWhile { it.isLetter() }
fun probe(): String =
    try {
        ("a1b".takeLastWhile { it.isLetter() }).toString()
    } catch (e: Exception) {
        "threw"
    }
