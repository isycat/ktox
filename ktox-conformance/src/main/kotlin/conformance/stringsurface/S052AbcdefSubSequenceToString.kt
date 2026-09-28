package conformance.stringsurface.s052abcdefsubsequencetostring

// "abcdef".subSequence(1, 3).toString()
fun probe(): String =
    try {
        ("abcdef".subSequence(1, 3).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
