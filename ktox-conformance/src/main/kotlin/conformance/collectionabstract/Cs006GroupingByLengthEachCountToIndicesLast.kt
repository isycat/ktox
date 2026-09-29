package conformance.collectionabstract.cs006groupingbylengtheachcounttoindiceslast

private val ws: Collection<String> = setOf("b", "a", "c")
private val xs: Collection<Int> = setOf(3, 1, 2)

// ws.groupingBy { it.length }.eachCount()
private fun p01(): String =
    try {
        (ws.groupingBy { it.length }.eachCount()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.groupingBy { it % 2 }.fold(0) { acc, x -> acc + x }
private fun p02(): String =
    try {
        (xs.groupingBy { it % 2 }.fold(0) { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.groupingBy { it % 2 }.reduce { _, acc, x -> acc * x }
private fun p03(): String =
    try {
        (xs.groupingBy { it % 2 }.reduce { _, acc, x -> acc * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.groupingBy { it % 2 }.aggregate { _, acc: Int?, x, first -> if (first) x else acc!! + x }
private fun p04(): String =
    try {
        (xs.groupingBy { it % 2 }.aggregate { _, acc: Int?, x, first -> if (first) x else acc!! + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.groupingBy { it % 2 }.eachCountTo(mutableMapOf(7 to 7))
private fun p05(): String =
    try {
        (xs.groupingBy { it % 2 }.eachCountTo(mutableMapOf(7 to 7))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.ifEmpty { listOf(9) }
private fun p06(): String =
    try {
        (xs.ifEmpty { listOf(9) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOf(2)
private fun p07(): String =
    try {
        (xs.indexOf(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOf(9)
private fun p08(): String =
    try {
        (xs.indexOf(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOfFirst { it < 3 }
private fun p09(): String =
    try {
        (xs.indexOfFirst { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOfLast { it < 3 }
private fun p10(): String =
    try {
        (xs.indexOfLast { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices
private fun p11(): String =
    try {
        (xs.indices).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices.last
private fun p12(): String =
    try {
        (xs.indices.last).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
