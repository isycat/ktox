package conformance.stringsurface.s007atrim

// "  a  ".trim()
fun probe(): String =
    try {
        ("  a  ".trim()).toString()
    } catch (e: Exception) {
        "threw"
    }
