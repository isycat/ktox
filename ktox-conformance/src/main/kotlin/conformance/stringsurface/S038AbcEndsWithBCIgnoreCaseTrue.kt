package conformance.stringsurface.s038abcendswithbcignorecasetrue

// "abc".endsWith("BC", ignoreCase = true)
fun probe(): String =
    try {
        ("abc".endsWith("BC", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
