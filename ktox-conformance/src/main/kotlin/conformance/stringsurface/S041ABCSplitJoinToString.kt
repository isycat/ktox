package conformance.stringsurface.s041abcsplitjointostring

// "a1b2c".split("1", "2").joinToString("|")
fun probe(): String =
    try {
        ("a1b2c".split("1", "2").joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
