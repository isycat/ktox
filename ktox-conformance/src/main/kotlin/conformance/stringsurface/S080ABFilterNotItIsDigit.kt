package conformance.stringsurface.s080abfilternotitisdigit

// "a1b2".filterNot { it.isDigit() }
fun probe(): String =
    try {
        ("a1b2".filterNot { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
