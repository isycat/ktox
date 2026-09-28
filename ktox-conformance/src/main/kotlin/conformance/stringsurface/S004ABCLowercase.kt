package conformance.stringsurface.s004abclowercase

// "ABC".lowercase()
fun probe(): String =
    try {
        ("ABC".lowercase()).toString()
    } catch (e: Exception) {
        "threw"
    }
