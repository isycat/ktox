package conformance.stringsurface.s142abcblastindexofb

// "abcb".lastIndexOf('b')
fun probe(): String =
    try {
        ("abcb".lastIndexOf('b')).toString()
    } catch (e: Exception) {
        "threw"
    }
