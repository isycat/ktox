package conformance.languageshapes.buildstringappendsandrepeats

fun probe(): String {
    val s = buildString {
        append("a")
        append(1)
        repeat(2) { append("x") }
    }
    return s + "|" + s.length
}
