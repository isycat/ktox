package conformance.stringequalsnull.equalswithanulloperandanswerswhatkotlinanswers

fun probe(): String {
    val on = true
    val off = false
    val none: String? = null
    val upper: String? = "A"
    return listOf(
        none.equals(null, ignoreCase = true),
        none.equals("a", ignoreCase = true),
        "a".equals(null, ignoreCase = true),
        upper.equals("a", ignoreCase = true),
        none.equals(null, ignoreCase = on),
        none.equals("a", ignoreCase = on),
        "a".equals(none, ignoreCase = on),
        none.equals(null, ignoreCase = off),
        "a".equals(none, ignoreCase = off),
        upper.equals(none, ignoreCase = false),
    ).joinToString("|")
}
