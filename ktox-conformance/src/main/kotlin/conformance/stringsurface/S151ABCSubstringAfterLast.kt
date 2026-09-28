package conformance.stringsurface.s151abcsubstringafterlast

// "a_b_c".substringAfterLast('_')
fun probe(): String =
    try {
        ("a_b_c".substringAfterLast('_')).toString()
    } catch (e: Exception) {
        "threw"
    }
