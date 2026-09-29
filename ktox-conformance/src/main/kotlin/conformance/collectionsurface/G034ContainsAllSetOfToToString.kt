package conformance.collectionsurface.g034containsallsetoftotostring

private val s = setOf(1, 2, 3)
private val ws = listOf("b", "a", "c")

// s.containsAll(setOf(1, 2))
private fun p01(): String =
    try {
        (s.containsAll(setOf(1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.elementAt(1)
private fun p02(): String =
    try {
        (s.elementAt(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.indexOf(3)
private fun p03(): String =
    try {
        (s.indexOf(3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.isEmpty()
private fun p04(): String =
    try {
        (s.isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.any { it > 2 }
private fun p05(): String =
    try {
        (s.any { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.joinToString("|")
private fun p06(): String =
    try {
        (s.joinToString("|")).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.zip(ws)
private fun p07(): String =
    try {
        (s.zip(ws)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.chunked(2)
private fun p08(): String =
    try {
        (s.chunked(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.partition { it > 1 }
private fun p09(): String =
    try {
        (s.partition { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.groupBy { it % 2 }
private fun p10(): String =
    try {
        (s.groupBy { it % 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.associateWith { it * it }
private fun p11(): String =
    try {
        (s.associateWith { it * it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// s.toString()
private fun p12(): String =
    try {
        (s.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
