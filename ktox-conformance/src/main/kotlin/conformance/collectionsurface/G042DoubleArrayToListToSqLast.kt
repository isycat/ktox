package conformance.collectionsurface.g042doublearraytolisttosqlast

private val sq get() = sequenceOf(3, 1, 2)

// DoubleArray(2) { it / 2.0 }.toList()
private fun p01(): String =
    try {
        (DoubleArray(2) { it / 2.0 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// CharArray(2) { 'a' + it }.concatToString()
private fun p02(): String =
    try {
        (CharArray(2) { 'a' + it }.concatToString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// LongArray(2) { it * 2L }.toList()
private fun p03(): String =
    try {
        (LongArray(2) { it * 2L }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyArray<Int>().size
private fun p04(): String =
    try {
        (emptyArray<Int>().size).toString()
    } catch (e: Exception) {
        "threw"
    }

// arrayListOf(1, 2).apply { add(3) }
private fun p05(): String =
    try {
        (arrayListOf(1, 2).apply { add(3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// List(3) { it * 2 }
private fun p06(): String =
    try {
        (List(3) { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// MutableList(2) { "x" + it }
private fun p07(): String =
    try {
        (MutableList(2) { "x" + it }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.toList()
private fun p08(): String =
    try {
        (sq.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.map { it * 2 }.toList()
private fun p09(): String =
    try {
        (sq.map { it * 2 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.filter { it > 1 }.toList()
private fun p10(): String =
    try {
        (sq.filter { it > 1 }.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.first()
private fun p11(): String =
    try {
        (sq.first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// sq.last()
private fun p12(): String =
    try {
        (sq.last()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
