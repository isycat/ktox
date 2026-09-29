package conformance.collectionabstract.il021flatmaplistoftogroupingbyfold

private val xs: Iterable<Int> = listOf(3, 1, 2)
private val ws: Iterable<String> = listOf("b", "a", "c")

// xs.flatMap { listOf(it, it) }
private fun p01(): String =
    try {
        (xs.flatMap { listOf(it, it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapIndexed { i, x -> listOf(i, x) }
private fun p02(): String =
    try {
        (xs.flatMapIndexed { i, x -> listOf(i, x) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapTo(mutableListOf(0)) { listOf(it) }
private fun p03(): String =
    try {
        (xs.flatMapTo(mutableListOf(0)) { listOf(it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.fold(10) { acc, x -> acc - x }
private fun p04(): String =
    try {
        (xs.fold(10) { acc, x -> acc - x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.foldIndexed(0) { i, acc, x -> acc + i * x }
private fun p05(): String =
    try {
        (xs.foldIndexed(0) { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; xs.forEach { t += it }; t }
private fun p06(): String =
    try {
        (run { var t = 0; xs.forEach { t += it }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; xs.forEachIndexed { i, x -> t += i * x }; t }
private fun p07(): String =
    try {
        (run { var t = 0; xs.forEachIndexed { i, x -> t += i * x }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupBy { it.length }
private fun p08(): String =
    try {
        (ws.groupBy { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupBy({ it.length }, { it.uppercase() })
private fun p09(): String =
    try {
        (ws.groupBy({ it.length }, { it.uppercase() })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupByTo(mutableMapOf<Int, MutableList<String>>()) { it.length }
private fun p10(): String =
    try {
        (ws.groupByTo(mutableMapOf<Int, MutableList<String>>()) { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupingBy { it.length }.eachCount()
private fun p11(): String =
    try {
        (ws.groupingBy { it.length }.eachCount()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.groupingBy { it % 2 }.fold(0) { acc, x -> acc + x }
private fun p12(): String =
    try {
        (xs.groupingBy { it % 2 }.fold(0) { acc, x -> acc + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
