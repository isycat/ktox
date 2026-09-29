package conformance.collectionsurface.g048steplasttotolist

// (1..9 step 2).last
private fun p01(): String =
    try {
        ((1..9 step 2).last).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).reversed().toList()
private fun p02(): String =
    try {
        ((1..3).reversed().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).contains(2)
private fun p03(): String =
    try {
        ((1..3).contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 5 in 1..3
private fun p04(): String =
    try {
        (5 in 1..3).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).isEmpty()
private fun p05(): String =
    try {
        ((1..3).isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (3..1).isEmpty()
private fun p06(): String =
    try {
        ((3..1).isEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).average()
private fun p07(): String =
    try {
        ((1..3).average()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).filter { it > 1 }
private fun p08(): String =
    try {
        ((1..3).filter { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).fold(0) { a, x -> a + x }
private fun p09(): String =
    try {
        ((1..3).fold(0) { a, x -> a + x }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).joinToString("")
private fun p10(): String =
    try {
        ((1..3).joinToString("")).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).random() in 1..3
private fun p11(): String =
    try {
        ((1..3).random() in 1..3).toString()
    } catch (e: Exception) {
        "threw"
    }

// ('a'..'c').toList()
private fun p12(): String =
    try {
        (('a'..'c').toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
