package conformance.stringsurface.s127digittochartostring

// 7.digitToChar().toString()
fun probe(): String =
    try {
        (7.digitToChar().toString()).toString()
    } catch (e: Exception) {
        "threw"
    }
