package conformance.mapkeysfromone.g001mgettoinm

private val m = mapOf(1 to 10, 2 to 20)
private val mm get() = mutableMapOf(1 to 10, 2 to 20)

// m.get(2)
private fun p01(): String =
    try {
        (m.get(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m[2]
private fun p02(): String =
    try {
        (m[2]).toString()
    } catch (e: Exception) {
        "threw"
    }

// m[9]
private fun p03(): String =
    try {
        (m[9]).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getValue(1)
private fun p04(): String =
    try {
        (m.getValue(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getOrDefault(9, 7)
private fun p05(): String =
    try {
        (m.getOrDefault(9, 7)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.getOrElse(9) { 9 }
private fun p06(): String =
    try {
        (m.getOrElse(9) { 9 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mm.getOrPut(9) { 5 } + mm.size
private fun p07(): String =
    try {
        (mm.getOrPut(9) { 5 } + mm.size).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.containsKey(1)
private fun p08(): String =
    try {
        (m.containsKey(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 9 in m
private fun p09(): String =
    try {
        (9 in m).toString()
    } catch (e: Exception) {
        "threw"
    }

// 1 in m
private fun p10(): String =
    try {
        (1 in m).toString()
    } catch (e: Exception) {
        "threw"
    }

// 10 in m
private fun p11(): String =
    try {
        (10 in m).toString()
    } catch (e: Exception) {
        "threw"
    }

// 0 in m
private fun p12(): String =
    try {
        (0 in m).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
