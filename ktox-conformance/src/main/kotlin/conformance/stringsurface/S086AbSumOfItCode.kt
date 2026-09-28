package conformance.stringsurface.s086absumofitcode

// "ab".sumOf { it.code }
fun probe(): String =
    try {
        ("ab".sumOf { it.code }).toString()
    } catch (e: Exception) {
        "threw"
    }
