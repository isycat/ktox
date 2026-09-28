package conformance.stringsurface.equalsstartswithandendswithwithignorecase

fun probe(): String {
    return "" + "Abc".equals("aBC", ignoreCase = true) + "|" + "Abc".equals("abd", ignoreCase = true) + "|" + "Hello".startsWith("he", ignoreCase = true) + "|" + "Hello".endsWith("LO", ignoreCase = true) + "|" + "Hello".startsWith("he")
}
