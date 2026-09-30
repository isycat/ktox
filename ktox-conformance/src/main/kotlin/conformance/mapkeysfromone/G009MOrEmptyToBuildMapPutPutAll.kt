package conformance.mapkeysfromone.g009moremptytobuildmapputputall

private val m = mapOf(1 to 10, 2 to 20)

// m.orEmpty()
private fun p01(): String =
    try {
        (m.orEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (null as Map<Int, Int>?).orEmpty()
private fun p02(): String =
    try {
        ((null as Map<Int, Int>?).orEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (null as Map<Int, Int>?).isNullOrEmpty()
private fun p03(): String =
    try {
        ((null as Map<Int, Int>?).isNullOrEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.ifEmpty { mapOf(9 to 0) }
private fun p04(): String =
    try {
        (m.ifEmpty { mapOf(9 to 0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyMap<Int, Int>().ifEmpty { mapOf(9 to 0) }
private fun p05(): String =
    try {
        (emptyMap<Int, Int>().ifEmpty { mapOf(9 to 0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m == mapOf(2 to 20, 1 to 10)
private fun p06(): String =
    try {
        (m == mapOf(2 to 20, 1 to 10)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.hashCode() == mapOf(2 to 20, 1 to 10).hashCode()
private fun p07(): String =
    try {
        (m.hashCode() == mapOf(2 to 20, 1 to 10).hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toString()
private fun p08(): String =
    try {
        (m.toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// linkedMapOf(2 to 1, 1 to 2).keys
private fun p09(): String =
    try {
        (linkedMapOf(2 to 1, 1 to 2).keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// hashMapOf(1 to 1).values.toList()
private fun p10(): String =
    try {
        (hashMapOf(1 to 1).values.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableMapOf<Int, MutableList<Int>>().apply { getOrPut(1) { mutableListOf() }.add(1); getOrPut(1) { mutableListOf() }.add(2) }
private fun p11(): String =
    try {
        (mutableMapOf<Int, MutableList<Int>>().apply { getOrPut(1) { mutableListOf() }.add(1); getOrPut(1) { mutableListOf() }.add(2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// buildMap { put(1, 1); putAll(mapOf(2 to 2)) }
private fun p12(): String =
    try {
        (buildMap { put(1, 1); putAll(mapOf(2 to 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
