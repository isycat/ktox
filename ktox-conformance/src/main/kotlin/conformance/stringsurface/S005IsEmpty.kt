package conformance.stringsurface.s005isempty

// "".isEmpty()
fun probe(): String =
    try {
        ("".isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }
