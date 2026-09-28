package conformance.stringsurface.s081abmapituppercasejointostring

// "ab".map { it.uppercase() }.joinToString("")
fun probe(): String =
    try {
        ("ab".map { it.uppercase() }.joinToString("")).toString()
    } catch (e: Exception) {
        "threw"
    }
