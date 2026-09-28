package conformance.userinfixresolution.samenamedextensionsondifferentreceiversroutebythereceiver

class Speaker(val name: String)

infix fun Speaker.says(line: String): String = name + ": " + line

infix fun String.says(line: String): String = this + " says " + line

fun probe(): String {
    val s = Speaker("io")
    return (s says "hi") + " " + ("bob" says "yo") + " " + s.says("dot") + " " + "bob".says("dotted")
}
