package conformance.stringsurface.s018padstart

// "7".padStart(3, '0')
fun probe(): String =
    try {
        ("7".padStart(3, '0')).toString()
    } catch (e: Exception) {
        "threw"
    }
