package conformance.stringsurface.s079abfilteritisdigit

// "a1b2".filter { it.isDigit() }
fun probe(): String =
    try {
        ("a1b2".filter { it.isDigit() }).toString()
    } catch (e: Exception) {
        "threw"
    }
