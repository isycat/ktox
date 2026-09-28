package conformance.stringsurface.s155substringafterlastnone

// "".substringAfterLast("", "none")
fun probe(): String =
    try {
        ("".substringAfterLast("", "none")).toString()
    } catch (e: Exception) {
        "threw"
    }
