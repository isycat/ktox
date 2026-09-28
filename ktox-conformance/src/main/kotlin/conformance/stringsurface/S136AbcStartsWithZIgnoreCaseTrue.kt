package conformance.stringsurface.s136abcstartswithzignorecasetrue

// "abc".startsWith('Z', ignoreCase = true)
fun probe(): String =
    try {
        ("abc".startsWith('Z', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
