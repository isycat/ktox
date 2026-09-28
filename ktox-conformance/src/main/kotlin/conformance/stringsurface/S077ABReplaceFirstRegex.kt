package conformance.stringsurface.s077abreplacefirstregex

// "a1b2".replaceFirst(Regex("[0-9]"), "#")
fun probe(): String =
    try {
        ("a1b2".replaceFirst(Regex("[0-9]"), "#")).toString()
    } catch (e: Exception) {
        "threw"
    }
