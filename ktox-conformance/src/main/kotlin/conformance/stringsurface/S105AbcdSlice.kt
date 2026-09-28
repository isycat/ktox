package conformance.stringsurface.s105abcdslice

// "abcd".slice(1..2)
fun probe(): String =
    try {
        ("abcd".slice(1..2)).toString()
    } catch (e: Exception) {
        "threw"
    }
