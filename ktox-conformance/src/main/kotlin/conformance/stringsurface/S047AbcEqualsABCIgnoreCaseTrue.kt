package conformance.stringsurface.s047abcequalsabcignorecasetrue

// "abc".equals("ABC", ignoreCase = true)
fun probe(): String =
    try {
        ("abc".equals("ABC", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
