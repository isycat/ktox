package conformance.collectionabstract.cs001tocollectionmutablelistoftoany

private val xs: Collection<Int> = setOf(3, 1, 2)
private val ws: Collection<String> = setOf("b", "a", "c")

// xs.toCollection(mutableListOf(9))
private fun p01(): String =
    try {
        (xs.toCollection(mutableListOf(9))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.toCollection(mutableSetOf(1))
private fun p02(): String =
    try {
        (xs.toCollection(mutableSetOf(1))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.toCollection(ArrayList())
private fun p03(): String =
    try {
        (ws.toCollection(ArrayList())).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted().binarySearch(2)
private fun p04(): String =
    try {
        (xs.sorted().binarySearch(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted().binarySearch(5)
private fun p05(): String =
    try {
        (xs.sorted().binarySearch(5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.sorted().binarySearch(0)
private fun p06(): String =
    try {
        (xs.sorted().binarySearch(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sorted().binarySearch("b")
private fun p07(): String =
    try {
        (ws.sorted().binarySearch("b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinTo(StringBuilder("<"), "-").append(">").toString()
private fun p08(): String =
    try {
        (xs.joinTo(StringBuilder("<"), "-").append(">").toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinTo(StringBuilder(), prefix = "[", postfix = "]") { (it * 2).toString() }.toString()
private fun p09(): String =
    try {
        (xs.joinTo(StringBuilder(), prefix = "[", postfix = "]") { (it * 2).toString() }.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.all { it > 0 }
private fun p10(): String =
    try {
        (xs.all { it > 0 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.any { it > 2 }
private fun p11(): String =
    try {
        (xs.any { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.any()
private fun p12(): String =
    try {
        (xs.any()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
