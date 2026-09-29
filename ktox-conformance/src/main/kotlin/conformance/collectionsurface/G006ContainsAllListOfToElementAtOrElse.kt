package conformance.collectionsurface.g006containsalllistoftoelementatorelse

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")

// xs.containsAll(listOf(1, 9))
private fun p01(): String =
    try {
        (xs.containsAll(listOf(1, 9))).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.count()
private fun p02(): String =
    try {
        (xs.count()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.count { it > 1 }
private fun p03(): String =
    try {
        (xs.count { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 1, 2).distinct()
private fun p04(): String =
    try {
        (listOf(1, 1, 2).distinct()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.distinctBy { it.length }
private fun p05(): String =
    try {
        (ws.distinctBy { it.length }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.drop(1)
private fun p06(): String =
    try {
        (xs.drop(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.drop(9)
private fun p07(): String =
    try {
        (xs.drop(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.dropLast(1)
private fun p08(): String =
    try {
        (xs.dropLast(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.dropLastWhile { it < 3 }
private fun p09(): String =
    try {
        (xs.dropLastWhile { it < 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.dropWhile { it > 2 }
private fun p10(): String =
    try {
        (xs.dropWhile { it > 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.elementAt(1)
private fun p11(): String =
    try {
        (xs.elementAt(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.elementAtOrElse(7) { it * 2 }
private fun p12(): String =
    try {
        (xs.elementAtOrElse(7) { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
