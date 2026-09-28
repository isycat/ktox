package conformance.userinfixresolution.overloadsononereceiveraretoldapartbyafunctiontypeparameter

class Speaker(val name: String)

infix fun Speaker.says(line: String): String = name + ": " + line

infix fun Speaker.says(line: () -> String): String = name + "~ " + line()

fun probe(): String {
    val s = Speaker("io")
    return (s says "hi") + " " + (s says { "later" }) + " " + s.says("dot") + " " + s.says { "dotlater" }
}
