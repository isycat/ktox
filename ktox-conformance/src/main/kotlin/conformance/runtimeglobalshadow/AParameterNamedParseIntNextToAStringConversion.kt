package conformance.runtimeglobalshadow.aparameternamedparseintnexttoastringconversion

fun parsedThrough(parseInt: Int): String {
    val Object = "9"
    val String = "x"
    val parsed = Object.toInt() + parseInt
    return "$parsed,$String"
}

fun probe(): String = parsedThrough(4)
