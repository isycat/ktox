package conformance.stringsurface.s055ifblankz

// "".ifBlank { "z" }
fun probe(): String =
    try {
        ("".ifBlank { "z" }).toString()
    } catch (e: Exception) {
        "threw"
    }
