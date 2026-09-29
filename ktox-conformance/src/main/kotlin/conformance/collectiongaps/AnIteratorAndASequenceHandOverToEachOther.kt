package conformance.collectiongaps.aniteratorandasequencehandovertoeachother

private val xs = listOf(3, 1, 2)

fun walked(): String {
    val steps = sequenceOf(3, 1, 2).iterator()
    var text = ""
    while (steps.hasNext()) text += steps.next()
    return text
}

fun generated(): String {
    val steps = generateSequence(1) { it + 1 }.iterator()
    return "" + steps.next() + steps.next() + steps.hasNext()
}

fun counted(): List<Int> {
    var n = 0
    return generateSequence { if (n < 3) n++ else null }.toList()
}

fun rest(): List<Int> {
    val steps = xs.iterator()
    steps.next()
    return steps.asSequence().map { it * 2 }.toList()
}

fun probe(): String =
    "" + xs.iterator().asSequence().toList() + rest() + walked() + generated() + counted() +
        listOf("b", "ac").asSequence().flatMap { it.asSequence() }.joinToString("") +
        sequenceOf(1, 2).flatMap { sequenceOf(it, it) }.toList() + sequenceOf(listOf(1), listOf(2, 3)).flatten().toList()
