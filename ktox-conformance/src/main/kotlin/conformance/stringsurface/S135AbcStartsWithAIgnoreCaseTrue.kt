package conformance.stringsurface.s135abcstartswithaignorecasetrue

// "abc".startsWith('A', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".startsWith('A', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
