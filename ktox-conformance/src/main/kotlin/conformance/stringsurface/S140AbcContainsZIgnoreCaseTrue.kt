package conformance.stringsurface.s140abccontainszignorecasetrue

// "abc".contains('Z', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".contains('Z', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
