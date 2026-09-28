package conformance.userinfixresolution.amembernamedlikeanoperatoristhememberandtheoperatorsstayoper

class Row(val text: String) {
    infix fun or(other: Row): Row = Row(text + "|" + other.text)

    infix fun then(other: Row): Row = Row(text + ">" + other.text)
}

fun probe(): String {
    val a = Row("a")
    val b = Row("b")
    val flags = true or false
    val bits = 1 or 2
    return "" + flags + " " + bits + " " + (a or b).text + " " + (a then b).text + " " + a.or(b).text
}
