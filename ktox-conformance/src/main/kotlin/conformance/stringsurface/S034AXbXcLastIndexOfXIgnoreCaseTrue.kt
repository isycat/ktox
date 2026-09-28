package conformance.stringsurface.s034axbxclastindexofxignorecasetrue

// "aXbXc".lastIndexOf("x", ignoreCase = true)
fun probe(): String =
    try {
        ("aXbXc".lastIndexOf("x", ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
