package conformance.collectionsurface.g047generatesequenceifelsetofirst

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// run { var n = 0; generateSequence { if (n < 3) n++ else null }.toList() }
private fun p01(): String =
    try {
        (run { var n = 0; generateSequence { if (n < 3) n++ else null }.toList() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.asSequence().filter { it > 1 }.map { it * 2 }.sorted().toList()
private fun p02(): String =
    try {
        (xs.asSequence().filter { it > 1 }.map { it * 2 }.sorted().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.asSequence().flatMap { it.asSequence() }.joinToString("")
private fun p03(): String =
    try {
        (ws.asSequence().flatMap { it.asSequence() }.joinToString("")).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).toList()
private fun p04(): String =
    try {
        ((1..3).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).map { it * 2 }
private fun p05(): String =
    try {
        ((1..3).map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1 until 4).toList()
private fun p06(): String =
    try {
        ((1 until 4).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (3 downTo 1).toList()
private fun p07(): String =
    try {
        ((3 downTo 1).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..9 step 3).toList()
private fun p08(): String =
    try {
        ((1..9 step 3).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (9 downTo 1 step 4).toList()
private fun p09(): String =
    try {
        ((9 downTo 1 step 4).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).sum()
private fun p10(): String =
    try {
        ((1..3).sum()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).count()
private fun p11(): String =
    try {
        ((1..3).count()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).first
private fun p12(): String =
    try {
        ((1..3).first).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
