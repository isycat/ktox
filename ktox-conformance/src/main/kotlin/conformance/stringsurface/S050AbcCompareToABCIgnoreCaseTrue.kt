package conformance.stringsurface.s050abccomparetoabcignorecasetrue

// "abc".compareTo("ABC", ignoreCase = true)
fun probe(): String =
    try {
        ("abc".compareTo("ABC", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
