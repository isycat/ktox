package conformance.stringsurface.s084abnoneitisdigit

// "ab".none { it.isDigit() }
fun probe(): String =
    try {
        ("ab".none { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
