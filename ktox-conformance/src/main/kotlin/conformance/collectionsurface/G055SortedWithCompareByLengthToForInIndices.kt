package conformance.collectionsurface.g055sortedwithcomparebylengthtoforinindices

private val ws = listOf("b", "a", "c")
private val xs = listOf(3, 1, 2)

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

// maxOf(1, 2)
private fun p04(): String =
    try {
        (maxOf(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// maxOf(1, 2, 3)
private fun p05(): String =
    try {
        (maxOf(1, 2, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// minOf(1.5, 0.5)
private fun p06(): String =
    try {
        (minOf(1.5, 0.5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// minOf("b", "a")
private fun p07(): String =
    try {
        (minOf("b", "a")).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.iterator().asSequence().toList()
private fun p08(): String =
    try {
        (xs.iterator().asSequence().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.withIndex().maxBy { it.value }.index
private fun p09(): String =
    try {
        (xs.withIndex().maxBy { it.value }.index).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices.map { xs[it] }
private fun p10(): String =
    try {
        (xs.indices.map { xs[it] }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices.reversed().toList()
private fun p11(): String =
    try {
        (xs.indices.reversed().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// for (i in xs.indices) if (xs[i] == 1) return i.toString()
private fun p12(): String {
    for (i in xs.indices) if (xs[i] == 1) return i.toString()
    return "none"
}

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
