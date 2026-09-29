package conformance.collectionsurface.g011nulllistinttolistoflastindexof

private val xs = listOf(3, 1, 2)

// (null as List<Int>?).isNullOrEmpty()
private fun p01(): String =
    try {
        ((null as List<Int>?).isNullOrEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.iterator().next()
private fun p02(): String =
    try {
        (xs.iterator().next()).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val it = xs.iterator(); var t = ""; while (it.hasNext()) t += it.next(); t }
private fun p03(): String =
    try {
        (run { val it = xs.iterator(); var t = ""; while (it.hasNext()) t += it.next(); t }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinToString()
private fun p04(): String =
    try {
        (xs.joinToString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinToString(limit = 2)
private fun p05(): String =
    try {
        (xs.joinToString(limit = 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinToString(limit = 2, truncated = "?")
private fun p06(): String =
    try {
        (xs.joinToString(limit = 2, truncated = "?")).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.joinToString("-", "<", ">") { (it * it).toString() }
private fun p07(): String =
    try {
        (xs.joinToString("-", "<", ">") { (it * it).toString() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.last()
private fun p08(): String =
    try {
        (xs.last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.last { it > 1 }
private fun p09(): String =
    try {
        (xs.last { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastIndex
private fun p10(): String =
    try {
        (xs.lastIndex).toString()
    } catch (e: Exception) {
        "threw"
    }

// xs.lastIndexOf(2)
private fun p11(): String =
    try {
        (xs.lastIndexOf(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 2, 1).lastIndexOf(1)
private fun p12(): String =
    try {
        (listOf(1, 2, 1).lastIndexOf(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
