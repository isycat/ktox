package conformance.languageshapes.adowhilerunsitsbodyfirst

fun probe(): String {
    var i = 0
    var out = ""
    do {
        out += i
        i += 2
    } while (i < 5)
    return out
}
