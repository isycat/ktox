package conformance.collectionabstract.il023jointostringlimittruncatedtomaptomutablelistof

private val xs: Iterable<Int> = listOf(3, 1, 2)

// xs.joinToString(limit = 2, truncated = "?")
private fun p01(): String =
    try {
        (xs.joinToString(limit = 2, truncated = "?")).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinToString("-", "<", ">") { (it * it).toString() }
private fun p02(): String =
    try {
        (xs.joinToString("-", "<", ">") { (it * it).toString() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.last()
private fun p03(): String =
    try {
        (xs.last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.last { it > 1 }
private fun p04(): String =
    try {
        (xs.last { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastIndexOf(2)
private fun p05(): String =
    try {
        (xs.lastIndexOf(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastOrNull()
private fun p06(): String =
    try {
        (xs.lastOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastOrNull { it > 5 }
private fun p07(): String =
    try {
        (xs.lastOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.map { it * 2 }
private fun p08(): String =
    try {
        (xs.map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexed { i, x -> i * x }
private fun p09(): String =
    try {
        (xs.mapIndexed { i, x -> i * x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapIndexedNotNull { i, x -> if (i == 1) null else x }
private fun p10(): String =
    try {
        (xs.mapIndexedNotNull { i, x -> if (i == 1) null else x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapNotNull { if (it == 1) null else it }
private fun p11(): String =
    try {
        (xs.mapNotNull { if (it == 1) null else it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.mapTo(mutableListOf(0)) { it + 1 }
private fun p12(): String =
    try {
        (xs.mapTo(mutableListOf(0)) { it + 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
