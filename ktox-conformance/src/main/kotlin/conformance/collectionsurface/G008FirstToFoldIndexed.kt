package conformance.collectionsurface.g008firsttofoldindexed

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")
private val s = setOf(1, 2, 3)

// xs.first()
private fun p01(): String =
    try {
        (xs.first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.first { it < 3 }
private fun p02(): String =
    try {
        (xs.first { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.firstOrNull { it > 5 }
private fun p03(): String =
    try {
        (xs.firstOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().firstOrNull()
private fun p04(): String =
    try {
        (emptyList<Int>().firstOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.firstNotNullOf { it.takeIf { s -> s > "a" } }
private fun p05(): String =
    try {
        (ws.firstNotNullOf { it.takeIf { s -> s > "a" } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.firstNotNullOfOrNull { it.takeIf { s -> s > "z" } }
private fun p06(): String =
    try {
        (ws.firstNotNullOfOrNull { it.takeIf { s -> s > "z" } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMap { listOf(it, it) }
private fun p07(): String =
    try {
        (xs.flatMap { listOf(it, it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapIndexed { i, x -> listOf(i, x) }
private fun p08(): String =
    try {
        (xs.flatMapIndexed { i, x -> listOf(i, x) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.flatMapTo(mutableListOf(0)) { listOf(it) }
private fun p09(): String =
    try {
        (xs.flatMapTo(mutableListOf(0)) { listOf(it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(listOf(1), listOf(2, 3)).flatten()
private fun p10(): String =
    try {
        (listOf(listOf(1), listOf(2, 3)).flatten()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.fold(10) { acc, x -> acc - x }
private fun p11(): String =
    try {
        (xs.fold(10) { acc, x -> acc - x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.foldIndexed(0) { i, acc, x -> acc + i * x }
private fun p12(): String =
    try {
        (xs.foldIndexed(0) { i, acc, x -> acc + i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
