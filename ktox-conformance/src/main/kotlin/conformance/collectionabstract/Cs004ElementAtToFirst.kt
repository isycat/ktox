package conformance.collectionabstract.cs004elementattofirst

private val xs: Collection<Int> = setOf(3, 1, 2)

// xs.elementAt(1)
private fun p01(): String =
    try {
        (xs.elementAt(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.elementAtOrElse(7) { it * 2 }
private fun p02(): String =
    try {
        (xs.elementAtOrElse(7) { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.elementAtOrNull(7)
private fun p03(): String =
    try {
        (xs.elementAtOrNull(7)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filter { it > 1 }
private fun p04(): String =
    try {
        (xs.filter { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filterIndexed { i, x -> i + x > 2 }
private fun p05(): String =
    try {
        (xs.filterIndexed { i, x -> i + x > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filterNot { it > 1 }
private fun p06(): String =
    try {
        (xs.filterNot { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filterTo(mutableListOf(0)) { it > 1 }
private fun p07(): String =
    try {
        (xs.filterTo(mutableListOf(0)) { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filterNotTo(mutableListOf(0)) { it > 1 }
private fun p08(): String =
    try {
        (xs.filterNotTo(mutableListOf(0)) { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.filterIndexedTo(mutableListOf<Int>()) { i, _ -> i > 0 }
private fun p09(): String =
    try {
        (xs.filterIndexedTo(mutableListOf<Int>()) { i, _ -> i > 0 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.find { it < 3 }
private fun p10(): String =
    try {
        (xs.find { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.findLast { it < 3 }
private fun p11(): String =
    try {
        (xs.findLast { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.first()
private fun p12(): String =
    try {
        (xs.first()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
