package conformance.mapkeysfromone.g005mtomaptom

private val m = mapOf(1 to 10, 2 to 20)

// m.toMap()
private fun p01(): String =
    try {
        (m.toMap()).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toMutableMap().also { it[3] = 30 }
private fun p02(): String =
    try {
        (m.toMutableMap().also { it[3] = 30 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.plus(3 to 30)
private fun p03(): String =
    try {
        (m.plus(3 to 30)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m + mapOf(1 to 90)
private fun p04(): String =
    try {
        (m + mapOf(1 to 90)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m + mapOf(3 to 30)
private fun p05(): String =
    try {
        (m + mapOf(3 to 30)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m + listOf(3 to 30, 4 to 40)
private fun p06(): String =
    try {
        (m + listOf(3 to 30, 4 to 40)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.minus(1)
private fun p07(): String =
    try {
        (m.minus(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m - 1
private fun p08(): String =
    try {
        (m - 1).toString()
    } catch (e: Exception) {
        "threw"
    }

// m - 10
private fun p09(): String =
    try {
        (m - 10).toString()
    } catch (e: Exception) {
        "threw"
    }

// m - listOf(1, 2)
private fun p10(): String =
    try {
        (m - listOf(1, 2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// m - setOf(2)
private fun p11(): String =
    try {
        (m - setOf(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { var x = m; x += 3 to 30; x }
private fun p12(): String =
    try {
        (run { var x = m; x += 3 to 30; x }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
