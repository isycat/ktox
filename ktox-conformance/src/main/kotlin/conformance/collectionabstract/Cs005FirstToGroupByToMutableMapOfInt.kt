package conformance.collectionabstract.cs005firsttogroupbytomutablemapofint

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.first { it < 3 }
private fun p01(): String =
    try {
        (xs.first { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.firstOrNull { it > 5 }
private fun p02(): String =
    try {
        (xs.firstOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMap { listOf(it, it) }
private fun p03(): String =
    try {
        (xs.flatMap { listOf(it, it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapIndexed { i, x -> listOf(i, x) }
private fun p04(): String =
    try {
        (xs.flatMapIndexed { i, x -> listOf(i, x) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapTo(mutableListOf(0)) { listOf(it) }
private fun p05(): String =
    try {
        (xs.flatMapTo(mutableListOf(0)) { listOf(it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.fold(10) { acc, x -> acc - x }
private fun p06(): String =
    try {
        (xs.fold(10) { acc, x -> acc - x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.foldIndexed(0) { i, acc, x -> acc + i * x }
private fun p07(): String =
    try {
        (xs.foldIndexed(0) { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; xs.forEach { t += it }; t }
private fun p08(): String =
    try {
        (run { var t = 0; xs.forEach { t += it }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var t = 0; xs.forEachIndexed { i, x -> t += i * x }; t }
private fun p09(): String =
    try {
        (run { var t = 0; xs.forEachIndexed { i, x -> t += i * x }; t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupBy { it.length }
private fun p10(): String =
    try {
        (ws.groupBy { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupBy({ it.length }, { it.uppercase() })
private fun p11(): String =
    try {
        (ws.groupBy({ it.length }, { it.uppercase() })).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.groupByTo(mutableMapOf<Int, MutableList<String>>()) { it.length }
private fun p12(): String =
    try {
        (ws.groupByTo(mutableMapOf<Int, MutableList<String>>()) { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
