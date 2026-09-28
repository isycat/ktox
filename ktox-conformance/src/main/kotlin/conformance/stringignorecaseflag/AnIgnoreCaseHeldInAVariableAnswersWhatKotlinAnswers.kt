package conformance.stringignorecaseflag.anignorecaseheldinavariableanswerswhatkotlinanswers

fun probe(): String {
    val on = true
    val off = false
    val mixed = "aXbX"
    return listOf(
        mixed.contains("x", ignoreCase = on),
        mixed.contains("x", ignoreCase = off),
        mixed.contains('x', ignoreCase = off),
        mixed.indexOf("x", ignoreCase = on),
        mixed.indexOf("x", ignoreCase = off),
        mixed.indexOf('x', ignoreCase = off),
        mixed.lastIndexOf("x", ignoreCase = on),
        mixed.lastIndexOf("x", ignoreCase = off),
        mixed.startsWith("AX", ignoreCase = on),
        mixed.startsWith("AX", ignoreCase = off),
        mixed.startsWith('A', ignoreCase = on),
        mixed.endsWith("bx", ignoreCase = on),
        mixed.endsWith("bx", ignoreCase = off),
        mixed.equals("AXBX", ignoreCase = on),
        mixed.equals("AXBX", ignoreCase = off),
        mixed.compareTo("AXBX", ignoreCase = on),
        mixed.compareTo("AXBX", ignoreCase = off),
    ).joinToString("|")
}
