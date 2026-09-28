package conformance.stringsurface.s139abccontainsbignorecasetrue

// "abc".contains('B', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".contains('B', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
