package conformance.stringsurface.s117abtolistsumofitcode

// "ab".toList().sumOf { it.code }
fun probe(): String =
    try {
        ("ab".toList().sumOf { it.code }).toString()
    } catch (e: Exception) {
        "threw"
    }
