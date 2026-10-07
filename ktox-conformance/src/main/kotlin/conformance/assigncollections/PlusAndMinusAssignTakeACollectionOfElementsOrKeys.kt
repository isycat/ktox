package conformance.assigncollections.plusandminusassigntakeacollectionofelementsorkeys

// `+=` and `-=` on a mutable collection or map take a single element (or entry, or key), or a collection of them: a
// list, a set, an array or a sequence. Each adds to or removes from THAT collection, as Kotlin's plusAssign and
// minusAssign do, and a collection on the right is never taken as one element.
private fun lists(): String {
    val items = mutableListOf(1, 2, 3, 4, 5)
    items -= listOf(1, 2)
    items -= setOf(5)
    items += listOf(6, 7)
    items += setOf(8)
    items += sequenceOf(9)
    items -= sequenceOf(6)
    items -= arrayOf(7)
    items += arrayOf(10)
    items -= 3
    items += 11
    return items.toString()
}

private fun sets(): String {
    val names = mutableSetOf("a", "b", "c", "d")
    names -= listOf("a", "b")
    names += listOf("e", "f")
    names -= setOf("c")
    names += setOf("g")
    names += sequenceOf("h")
    names -= sequenceOf("e")
    names -= arrayOf("f")
    names += arrayOf("i")
    names -= "d"
    names += "j"
    return names.toString()
}

private fun maps(): String {
    val ages = mutableMapOf(1 to 10, 2 to 20, 3 to 30, 4 to 40, 5 to 50)
    ages -= listOf(1, 2)
    ages -= setOf(5)
    ages += listOf(6 to 60, 7 to 70)
    ages += sequenceOf(8 to 80)
    ages += arrayOf(9 to 90)
    ages -= sequenceOf(6)
    ages -= arrayOf(7)
    ages -= 3
    ages += 10 to 100
    ages += mapOf(11 to 110)
    return ages.toString()
}

private fun throughThis(): String {
    val held = mutableMapOf(1 to 10, 2 to 20)
    held.apply { this -= listOf(1, 2) }
    val shared = mutableListOf(1, 2, 3)
    val alias = shared
    alias -= listOf(1, 3)
    return "$held $shared"
}

fun probe(): String = listOf(lists(), sets(), maps(), throughThis()).joinToString("\n")
