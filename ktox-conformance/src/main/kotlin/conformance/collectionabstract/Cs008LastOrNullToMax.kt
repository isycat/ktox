package conformance.collectionabstract.cs008lastornulltomax

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.lastOrNull()
private fun p01(): String =
    try {
        (xs.lastOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastOrNull { it > 5 }
private fun p02(): String =
    try {
        (xs.lastOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.map { it * 2 }
private fun p03(): String =
    try {
        (xs.map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexed { i, x -> i * x }
private fun p04(): String =
    try {
        (xs.mapIndexed { i, x -> i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexedNotNull { i, x -> if (i == 1) null else x }
private fun p05(): String =
    try {
        (xs.mapIndexedNotNull { i, x -> if (i == 1) null else x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapNotNull { if (it == 1) null else it }
private fun p06(): String =
    try {
        (xs.mapNotNull { if (it == 1) null else it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapTo(mutableListOf(0)) { it + 1 }
private fun p07(): String =
    try {
        (xs.mapTo(mutableListOf(0)) { it + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexedTo(mutableListOf<Int>()) { i, x -> i + x }
private fun p08(): String =
    try {
        (xs.mapIndexedTo(mutableListOf<Int>()) { i, x -> i + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapNotNullTo(mutableListOf<Int>()) { it.takeIf { x -> x > 1 } }
private fun p09(): String =
    try {
        (xs.mapNotNullTo(mutableListOf<Int>()) { it.takeIf { x -> x > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexedNotNullTo(mutableListOf<Int>()) { i, x -> x.takeIf { i > 0 } }
private fun p10(): String =
    try {
        (xs.mapIndexedNotNullTo(mutableListOf<Int>()) { i, x -> x.takeIf { i > 0 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.max()
private fun p11(): String =
    try {
        (xs.max()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.max()
private fun p12(): String =
    try {
        (ws.max()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
