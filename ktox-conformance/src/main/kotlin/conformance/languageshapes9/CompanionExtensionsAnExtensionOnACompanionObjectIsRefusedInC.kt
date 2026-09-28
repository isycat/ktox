package conformance.languageshapes9.companionextensionsanextensiononacompanionobjectisrefusedinc

class Counter {
    companion object {
        var created = 0
    }
}

fun Counter.Companion.bump(): Int {
    created++
    return created
}

fun Counter.Companion.describe(): String = "made " + created

fun probe(): String {
    Counter.bump()
    Counter.bump()
    return Counter.describe() + "|" + Counter.bump()
}
