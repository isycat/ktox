package conformance.stringsplitedge.splittakesignorecase2

fun probe(): String {
    val mixed = "aXbxc"
    val on = true
    val off = false
    return listOf(
        mixed.split("x", ignoreCase = true).joinToString("/"),
        mixed.split('x', ignoreCase = true).joinToString("/"),
        mixed.split("X", "b", ignoreCase = true).joinToString("/"),
        mixed.split("x", ignoreCase = true, limit = 2).joinToString("/"),
        mixed.split("x", ignoreCase = on).joinToString("/"),
        mixed.split("x", ignoreCase = off).joinToString("/"),
    ).joinToString("|")
}
