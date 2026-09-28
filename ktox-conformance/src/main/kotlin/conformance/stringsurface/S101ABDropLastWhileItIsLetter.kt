package conformance.stringsurface.s101abdroplastwhileitisletter

// "a1b".dropLastWhile { it.isLetter() }
fun probe(): String =
    try {
        ("a1b".dropLastWhile { it.isLetter() }).toString()
    } catch (e: Exception) {
        "threw"
    }
