package conformance.stringsurface.s053anbprependindent

// "a\nb".prependIndent("--")
fun probe(): String =
    try {
        ("a\nb".prependIndent("--")).toString()
    } catch (e: Exception) {
        "threw"
    }
