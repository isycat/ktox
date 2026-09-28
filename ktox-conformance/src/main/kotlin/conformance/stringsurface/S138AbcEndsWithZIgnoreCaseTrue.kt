package conformance.stringsurface.s138abcendswithzignorecasetrue

// "abc".endsWith('Z', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".endsWith('Z', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
