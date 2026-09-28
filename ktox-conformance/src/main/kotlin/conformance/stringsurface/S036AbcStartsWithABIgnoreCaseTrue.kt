package conformance.stringsurface.s036abcstartswithabignorecasetrue

// "abc".startsWith("AB", ignoreCase = true)
fun probe(): String =
    try {
        ("abc".startsWith("AB", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
