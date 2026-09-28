package conformance.stringsurface.s091aabgroupbyitsize

// "aab".groupBy { it }.size
fun probe(): String =
    try {
        ("aab".groupBy { it }.size).toString()
    } catch (e: Exception) {
        "threw"
    }
