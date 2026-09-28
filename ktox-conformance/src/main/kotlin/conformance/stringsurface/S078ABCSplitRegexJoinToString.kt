package conformance.stringsurface.s078abcsplitregexjointostring

// "a1b2c".split(Regex("[0-9]")).joinToString("|")
fun probe(): String =
    try {
        ("a1b2c".split(Regex("[0-9]")).joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
