package conformance.stringsurface.s059abcreplacefirstcharituppercase

// "abc".replaceFirstChar { it.uppercase() }
fun probe(): String =
    try {
        ("abc".replaceFirstChar { it.uppercase() }).toString()
    } catch (e: Exception) {
        "threw"
    }
