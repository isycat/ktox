package conformance.collectionedgeops.elementatanswerstheelementandthrowspasttheend

fun probe(): String {
    val items = listOf("a", "b", "c")
    val inRange = items.elementAt(1)
    var outOfRange = "?"
    try {
        outOfRange = items.elementAt(5)
    } catch (e: IndexOutOfBoundsException) {
        outOfRange = "ioobe"
    }
    val orNull = items.elementAtOrNull(5)
    val orElse = items.elementAtOrElse(5) { "e" + it }
    return inRange + "|" + outOfRange + "|" + orNull + "|" + orElse
}
