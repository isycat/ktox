package conformance.languageshapes.alabeledreturnleavesthelambdaonly

fun probe(): String {
    var seen = ""
    listOf(1, 2, 3, 4).forEach {
        if (it == 3) return@forEach
        seen += it
    }
    return seen
}
