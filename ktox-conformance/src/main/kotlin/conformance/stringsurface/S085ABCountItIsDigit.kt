package conformance.stringsurface.s085abcountitisdigit

// "a1b".count { it.isDigit() }
fun probe(): String =
    try {
        ("a1b".count { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
