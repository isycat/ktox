package conformance.stringsurface.s054anbreplaceindent

// "  a\n  b".replaceIndent("--")
fun probe(): String =
    try {
        ("  a\n  b".replaceIndent("--")).toString()
    } catch (e: Exception) {
        "threw"
    }
