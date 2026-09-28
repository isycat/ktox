package conformance.stringsurface.s103abcdwindowedjointostring

// "abcd".windowed(2).joinToString("|")
fun probe(): String =
    try {
        ("abcd".windowed(2).joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }
