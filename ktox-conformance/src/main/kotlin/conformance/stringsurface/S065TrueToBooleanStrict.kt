package conformance.stringsurface.s065truetobooleanstrict

// "true".toBooleanStrict()
fun probe(): String =
    try {
        ("true".toBooleanStrict()).toString()
    } catch (e: Exception) {
        "threw"
    }
