package conformance.collectiongaps.withindexandzipanswervaluesoftheirown

private val xs = listOf(3, 1, 2)

fun taken(): String {
    var text = ""
    for ((i, v) in xs.withIndex()) text += "" + i + v
    for (each in xs.withIndex()) text += "" + each.index + each.value
    return text
}

fun probe(): String =
    "" + xs.withIndex().toList() + xs.withIndex().first() + xs.withIndex().map { it.index + it.value } + taken() +
        (xs.withIndex().first() == xs.withIndex().first()) + xs.asSequence().withIndex().toList() +
        xs.asSequence().zip(sequenceOf("a", "b")).toList() + xs.asSequence().zipWithNext().toList() +
        xs.asSequence().zip(sequenceOf("a", "b")).first().second + xs.asSequence().zipWithNext { a, b -> a + b }.toList()
