package conformance.collectionsurface.g003arrayofarrayofarrayoftoany

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)
private val xs = listOf(3, 1, 2)

// arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepToString()
private fun p01(): String =
    try {
        (arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepToString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(3)))
private fun p02(): String =
    try {
        (arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(3)))).toString()
    } catch (e: Exception) {
        "threw"
    }

// arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(4)))
private fun p03(): String =
    try {
        (arrayOf(arrayOf(1, 2), arrayOf(3)).contentDeepEquals(arrayOf(arrayOf(1, 2), arrayOf(4)))).toString()
    } catch (e: Exception) {
        "threw"
    }

// arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode() == arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode()
private fun p04(): String =
    try {
        (arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode() == arrayOf(arrayOf(1), arrayOf(2)).contentDeepHashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val d = arrayOf(0, 0, 0, 0); arr.copyInto(d, 1); d.toList() }
private fun p05(): String =
    try {
        (run { val d = arrayOf(0, 0, 0, 0); arr.copyInto(d, 1); d.toList() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val d = intArrayOf(0, 0, 0, 0); ints.copyInto(d, 0, 1, 3); d.toList() }
private fun p06(): String =
    try {
        (run { val d = intArrayOf(0, 0, 0, 0); ints.copyInto(d, 0, 1, 3); d.toList() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val d = arrayOf(9, 9, 9); arr.copyInto(d).toList() }
private fun p07(): String =
    try {
        (run { val d = arrayOf(9, 9, 9); arr.copyInto(d).toList() }).toString()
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
