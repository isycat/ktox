package conformance.stringsurface.s063tobyteornull

// "999".toByteOrNull()
fun probe(): String =
    try {
        ("999".toByteOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
