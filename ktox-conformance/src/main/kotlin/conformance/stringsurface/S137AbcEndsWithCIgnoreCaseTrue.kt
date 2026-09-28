package conformance.stringsurface.s137abcendswithcignorecasetrue

// "abc".endsWith('C', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".endsWith('C', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
