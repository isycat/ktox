package conformance.stringsurface.s116atolistanyitisdigit

// "a1".toList().any { it.isDigit() }
fun probe(): String =
    try {
        ("a1".toList().any { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
