package conformance.userinfixresolution.anextensionnamedlikeanoperatoristheextensionwherethefrontend

infix fun Any.or(other: Any): String = "P(" + this + "," + other + ")"

fun probe(): String {
    val flags = true or false
    return "" + flags + " " + ("p" or "q")
}
