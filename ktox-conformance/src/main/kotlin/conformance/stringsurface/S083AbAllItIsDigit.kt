package conformance.stringsurface.s083aballitisdigit

// "ab".all { it.isDigit() }
fun probe(): String =
    try {
        ("ab".all { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
