package conformance.mapkeysfromone.g012buildmapputputtomutablemapofapplythis

private val m = mapOf(1 to 10, 2 to 20)

// buildMap { put(1, 10); put(2, 20) }.let { "" + (2 in it) + (20 in it) + (it - 2) }
private fun p01(): String =
    try {
        (buildMap { put(1, 10); put(2, 20) }.let { "" + (2 in it) + (20 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf(1 to 10).plus(2 to 20).minus(1).let { "" + (1 in it) + (2 in it) + (20 in it) }
private fun p02(): String =
    try {
        (mapOf(1 to 10).plus(2 to 20).minus(1).let { "" + (1 in it) + (2 in it) + (20 in it) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// sortedMapOf(2 to 20, 1 to 10).let { "" + (1 in it) + (10 in it) + (it - 1) + it.keys }
private fun p03(): String =
    try {
        (sortedMapOf(2 to 20, 1 to 10).let { "" + (1 in it) + (10 in it) + (it - 1) + it.keys }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toSortedMap().let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p04(): String =
    try {
        (m.toSortedMap().let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf(1 to 10, 2 to 20, 3 to 30).let { "" + (0 in it) + (3 in it) + (4 in it) + (30 in it) + it.size }
private fun p05(): String =
    try {
        (mapOf(1 to 10, 2 to 20, 3 to 30).let { "" + (0 in it) + (3 in it) + (4 in it) + (30 in it) + it.size }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableMapOf(1 to 10, 2 to 20, 3 to 30).apply { remove(2) }.let { "" + (2 in it) + (3 in it) + (30 in it) + it.size + (it - 3) }
private fun p06(): String =
    try {
        (mutableMapOf(1 to 10, 2 to 20, 3 to 30).apply { remove(2) }.let { "" + (2 in it) + (3 in it) + (30 in it) + it.size + (it - 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableMapOf(1 to 10).apply { this[2] = 20; this[3] = 30 }.let { "" + (3 in it) + (30 in it) + (it - 1) }
private fun p07(): String =
    try {
        (mutableMapOf(1 to 10).apply { this[2] = 20; this[3] = 30 }.let { "" + (3 in it) + (30 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07()).joinToString("\n")
