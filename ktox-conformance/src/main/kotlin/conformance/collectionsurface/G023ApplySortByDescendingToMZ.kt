package conformance.collectionsurface.g023applysortbydescendingtomz

private val ms get() = mutableListOf(3, 1, 2)
private val m = mapOf("a" to 1, "b" to 2)

// ms.apply { sortByDescending { -it } }
private fun p01(): String =
    try {
        (ms.apply { sortByDescending { -it } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { sortDescending() }
private fun p02(): String =
    try {
        (ms.apply { sortDescending() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { sortWith(compareBy { -it }) }
private fun p03(): String =
    try {
        (ms.apply { sortWith(compareBy { -it }) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { reverse() }
private fun p04(): String =
    try {
        (ms.apply { reverse() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { fill(0) }
private fun p05(): String =
    try {
        (ms.apply { fill(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { replaceAll { it * 2 } }
private fun p06(): String =
    try {
        (ms.apply { replaceAll { it * 2 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { this += 4; this += listOf(5); this -= 3 }
private fun p07(): String =
    try {
        (ms.apply { this += 4; this += listOf(5); this -= 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { shuffle() }.sorted()
private fun p08(): String =
    try {
        (ms.apply { shuffle() }.sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val it = ms.iterator(); while (it.hasNext()) if (it.next() == 1) it.remove(); ms }
private fun p09(): String =
    try {
        (run { val it = ms.iterator(); while (it.hasNext()) if (it.next() == 1) it.remove(); ms }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.subList(0, 2).apply { clear() }.size + ms.size
private fun p10(): String =
    try {
        (ms.subList(0, 2).apply { clear() }.size + ms.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// m["a"]
private fun p11(): String =
    try {
        (m["a"]).toString()
    } catch (e: Exception) {
        "threw"
    }

// m["z"]
private fun p12(): String =
    try {
        (m["z"]).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
