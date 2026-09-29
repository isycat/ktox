package conformance.collectionabstract.cs016sortedwithcomparebylengthtoindicesreversedtolist

private val ws: Collection<String> = setOf("b", "a", "c")
private val xs: Collection<Int> = setOf(3, 1, 2)

// ws.sortedWith(compareBy({ it.length }, { it }))
private fun p01(): String =
    try {
        (ws.sortedWith(compareBy({ it.length }, { it }))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedWith(Comparator { a, b -> b.compareTo(a) })
private fun p02(): String =
    try {
        (ws.sortedWith(Comparator { a, b -> b.compareTo(a) })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sortedWith(compareBy<String> { it.length }.reversed())
private fun p03(): String =
    try {
        (ws.sortedWith(compareBy<String> { it.length }.reversed())).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.iterator().asSequence().toList()
private fun p04(): String =
    try {
        (xs.iterator().asSequence().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().maxBy { it.value }.index
private fun p05(): String =
    try {
        (xs.withIndex().maxBy { it.value }.index).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices.reversed().toList()
private fun p06(): String =
    try {
        (xs.indices.reversed().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06()).joinToString("\n")
