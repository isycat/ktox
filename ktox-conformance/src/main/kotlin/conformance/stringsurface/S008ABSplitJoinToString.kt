package conformance.stringsurface.s008absplitjointostring

// "a,b".split(",").joinToString("|")
fun probe(): String =
    try {
        ("a,b".split(",").joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
