package conformance.collectionsurface.g030nullmapstringtobuildlistaddaddall

private val m = mapOf("a" to 1, "b" to 2)

// (null as Map<String, Int>?).orEmpty()
private fun p01(): String =
    try {
        ((null as Map<String, Int>?).orEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (null as Map<String, Int>?).isNullOrEmpty()
private fun p02(): String =
    try {
        ((null as Map<String, Int>?).isNullOrEmpty()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.ifEmpty { mapOf("z" to 0) }
private fun p03(): String =
    try {
        (m.ifEmpty { mapOf("z" to 0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// emptyMap<String, Int>().ifEmpty { mapOf("z" to 0) }
private fun p04(): String =
    try {
        (emptyMap<String, Int>().ifEmpty { mapOf("z" to 0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m == mapOf("b" to 2, "a" to 1)
private fun p05(): String =
    try {
        (m == mapOf("b" to 2, "a" to 1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.hashCode() == mapOf("b" to 2, "a" to 1).hashCode()
private fun p06(): String =
    try {
        (m.hashCode() == mapOf("b" to 2, "a" to 1).hashCode()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mapOf(1 to "x").entries.first().let { (k, v) -> v + k }
private fun p07(): String =
    try {
        (mapOf(1 to "x").entries.first().let { (k, v) -> v + k }).toString()
    } catch (e: Exception) {
        "threw"
    }

// linkedMapOf("b" to 1, "a" to 2).keys
private fun p08(): String =
    try {
        (linkedMapOf("b" to 1, "a" to 2).keys).toString()
    } catch (e: Exception) {
        "threw"
    }

// hashMapOf("a" to 1).values.toList()
private fun p09(): String =
    try {
        (hashMapOf("a" to 1).values.toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableMapOf<String, MutableList<Int>>().apply { getOrPut("a") { mutableListOf() }.add(1); getOrPut("a") { mutableListOf() }.add(2) }
private fun p10(): String =
    try {
        (mutableMapOf<String, MutableList<Int>>().apply { getOrPut("a") { mutableListOf() }.add(1); getOrPut("a") { mutableListOf() }.add(2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// buildMap { put("a", 1); putAll(mapOf("b" to 2)) }
private fun p11(): String =
    try {
        (buildMap { put("a", 1); putAll(mapOf("b" to 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// buildList { add(1); addAll(listOf(2, 3)); removeAt(0) }
private fun p12(): String =
    try {
        (buildList { add(1); addAll(listOf(2, 3)); removeAt(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
