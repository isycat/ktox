package conformance.stringsurface.s147abcsplitjointostring

// "a1b2c".split('1', '2').joinToString("|")
fun probe(): String =
    try {
        ("a1b2c".split('1', '2').joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
