package conformance.stringsurface.s026acommonprefixwithab

// "a".commonPrefixWith("ab")
fun probe(): String =
    try {
        ("a".commonPrefixWith("ab")).toString()
    } catch (e: Exception) {
        "threw"
    }
