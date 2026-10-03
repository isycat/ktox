package conformance.collectionfunctions.everycontaineranswersthecollectionfunctionskotlindeclares

// Kotlin's collection functions over every kind of container: a list, a set, a range, a map's entries and a String's
// characters. The To family adds to the destination it is given and answers that same destination; a set destination
// keeps one of each and a map destination's later key replaces its value.
fun probe(): String {
    val out = mutableListOf<String>()

    val destination = mutableListOf(0)
    val answered = listOf(1, 2).mapTo(destination) { it * 10 }
    answered.add(99)
    out += "mapTo $destination"
    out += "toCollection into a set ${listOf(3, 1, 3).toCollection(mutableSetOf(1))}"
    out += "associateByTo replaces ${listOf("a", "bb").associateByTo(mutableMapOf("bb" to "old")) { it }}"
    out += "groupByTo ${listOf("a", "bb", "cc").groupByTo(mutableMapOf<Int, MutableList<String>>()) { it.length }}"
    out += "filterNotTo ${setOf(1, 2, 3).filterNotTo(mutableListOf(0)) { it > 1 }}"
    out += "flatMapTo ${(1..2).flatMapTo(mutableListOf<Int>()) { listOf(it, -it) }}"

    out += "maxBy keeps the first ${listOf("bb", "aa", "c").maxBy { it.length }}"
    out += "minBy keeps the first ${listOf("c", "bb", "d").minBy { it.length }}"
    out += "maxBy on an empty list ${runCatching { emptyList<Int>().maxBy { it } }.isFailure}"
    out += "maxOfWith ${listOf("a", "ccc", "bb").maxOfWith(compareBy { it.length }) { it + "!" }}"
    out += "minOfWithOrNull ${emptyList<String>().minOfWithOrNull(naturalOrder()) { it }}"

    out += "minusElement ${listOf(listOf(1), listOf(2), listOf(1)).minusElement(listOf(1))}"
    out += "plusElement ${listOf(listOf(1)).plusElement(listOf(2))}"
    out += "a set's plusElement ${setOf(1, 2).plusElement(2)}"

    out += "reduceOrNull ${emptyList<Int>().reduceOrNull { a, b -> a + b }} ${listOf(1, 2, 3).reduceOrNull { a, b -> a * 10 + b }}"
    out += "reduceRightIndexed ${listOf(1, 2, 3).reduceRightIndexed { i, x, acc -> acc * 10 + i * x }}"
    out += "foldRightIndexed ${listOf(1, 2, 3).foldRightIndexed("") { i, x, acc -> "$acc$i$x" }}"
    out += "runningFoldIndexed ${listOf(1, 2, 3).runningFoldIndexed(0) { i, acc, x -> acc + i * x }}"
    out += "runningReduceIndexed ${listOf(1, 2, 3).runningReduceIndexed { i, acc, x -> acc + i * x }}"

    out += "dropLast ${listOf(1, 2, 3, 4, 5).dropLast(2)} ${"abcdef".dropLast(4)}"
    out += "dropLastWhile ${"abc12".dropLastWhile { it.isDigit() }}"
    out += "takeLastWhile ${"abc12".takeLastWhile { it.isDigit() }} ${listOf(1, 5, 6).takeLastWhile { it > 2 }}"
    out += "slice ${listOf(5, 6, 7).slice(listOf(2, 0))} ${"hello".slice(1..3)}"
    out += "a map's filterNot ${mapOf("a" to 1, "b" to 2).filterNot { it.value > 1 }}"
    out += "a String's filterNot ${"a1b2".filterNot { it.isDigit() }}"
    out += "findLast ${listOf(1, 4, 2, 5).findLast { it % 2 == 0 }}"
    out += "firstNotNullOfOrNull ${listOf("x", "12", "7").firstNotNullOfOrNull { it.toIntOrNull() }}"
    out += "concatToString ${charArrayOf('k', 't', 'o', 'x').concatToString()}"

    var seen = 0
    val same = listOf(1, 2, 3).onEach { seen += it }
    out += "onEach $same $seen"
    out += "toMutableMap copies ${mapOf(1 to "a").toMutableMap().apply { put(2, "b") }}"
    return out.joinToString("\n")
}
