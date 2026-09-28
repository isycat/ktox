package conformance.stringsurface.s056ifemptyz

// "".ifEmpty { "z" }
fun probe(): String =
    try {
        ("".ifEmpty { "z" }).toString()
    } catch (e: Exception) {
        "threw"
    }
