package conformance.stringsurface.s150abcsubstringbeforelast

// "a_b_c".substringBeforeLast('_')
fun probe(): String =
    try {
        ("a_b_c".substringBeforeLast('_')).toString()
    } catch (e: Exception) {
        "threw"
    }
