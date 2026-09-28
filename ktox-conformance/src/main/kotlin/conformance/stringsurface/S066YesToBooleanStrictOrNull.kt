package conformance.stringsurface.s066yestobooleanstrictornull

// "yes".toBooleanStrictOrNull()
fun probe(): String =
    try {
        ("yes".toBooleanStrictOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }
