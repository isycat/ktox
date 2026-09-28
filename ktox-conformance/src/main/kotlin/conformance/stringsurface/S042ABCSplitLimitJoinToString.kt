package conformance.stringsurface.s042abcsplitlimitjointostring

// "a_b_c".split("_", limit = 2).joinToString("|")
fun probe(): String =
    try {
        ("a_b_c".split("_", limit = 2).joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
