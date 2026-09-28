package conformance.stringsurface.s062tobyteornull

// "12".toByteOrNull()
fun probe(): String =
    try {
        ("12".toByteOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
