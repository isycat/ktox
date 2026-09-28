package conformance.stringsurface.s019anblinesjointostring

// "a\nb".lines().joinToString("|")
fun probe(): String =
    try {
        ("a\nb".lines().joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
