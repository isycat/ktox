package conformance.collectionsurface.g010groupingbyeachcounttomutablemapoftoisnotempty

private val xs = listOf(3, 1, 2)

// xs.groupingBy { it % 2 }.eachCountTo(mutableMapOf(7 to 7))
private fun p01(): String =
    try {
        (xs.groupingBy { it % 2 }.eachCountTo(mutableMapOf(7 to 7))).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyList<Int>().ifEmpty { listOf(9) }
private fun p02(): String =
    try {
        (emptyList<Int>().ifEmpty { listOf(9) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.ifEmpty { listOf(9) }
private fun p03(): String =
    try {
        (xs.ifEmpty { listOf(9) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOf(2)
private fun p04(): String =
    try {
        (xs.indexOf(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOf(9)
private fun p05(): String =
    try {
        (xs.indexOf(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOfFirst { it < 3 }
private fun p06(): String =
    try {
        (xs.indexOfFirst { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indexOfLast { it < 3 }
private fun p07(): String =
    try {
        (xs.indexOfLast { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices
private fun p08(): String =
    try {
        (xs.indices).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.indices.last
private fun p09(): String =
    try {
        (xs.indices.last).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.intersect(setOf(1, 9, 3))
private fun p10(): String =
    try {
        (xs.intersect(setOf(1, 9, 3))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.isEmpty()
private fun p11(): String =
    try {
        (xs.isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.isNotEmpty()
private fun p12(): String =
    try {
        (xs.isNotEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
