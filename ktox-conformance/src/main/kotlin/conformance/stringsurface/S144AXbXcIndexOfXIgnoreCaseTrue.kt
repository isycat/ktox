package conformance.stringsurface.s144axbxcindexofxignorecasetrue

// "aXbXc".indexOf('x', ignoreCase = true)
fun probe(): String =
    try {
        ("aXbXc".indexOf('x', ignoreCase = true)).toString()
    } catch (e: Exception) {
        "threw"
    }
