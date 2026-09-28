package conformance.stringsurface.s154substringbeforelastnone

// "".substringBeforeLast("", "none")
fun probe(): String =
    try {
        ("".substringBeforeLast("", "none")).toString()
    } catch (e: Exception) {
        "threw"
    }
