package conformance.stringsurface.s092abcdeftake

// "abcdef".take(2)
fun probe(): String =
    try {
        ("abcdef".take(2)).toString()
    } catch (e: Exception) {
        "threw"
    }
