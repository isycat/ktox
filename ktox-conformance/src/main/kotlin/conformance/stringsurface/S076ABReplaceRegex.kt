package conformance.stringsurface.s076abreplaceregex

// "a1b2".replace(Regex("[0-9]"), "#")
fun probe(): String =
    try {
        ("a1b2".replace(Regex("[0-9]"), "#")).toString()
    } catch (e: Exception) {
        "threw"
    }
