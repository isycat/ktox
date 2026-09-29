package conformance.collectionsurface.g050coerceintotripletruetolist

private val ps = listOf("a" to 1, "b" to 2)

// 2.coerceIn(3, 5)
private fun p01(): String =
    try {
        (2.coerceIn(3, 5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 7.coerceIn(3..5)
private fun p02(): String =
    try {
        (7.coerceIn(3..5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2.coerceAtLeast(3)
private fun p03(): String =
    try {
        (2.coerceAtLeast(3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 7.coerceAtMost(5)
private fun p04(): String =
    try {
        (7.coerceAtMost(5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2.5.coerceIn(1.0, 2.0)
private fun p05(): String =
    try {
        (2.5.coerceIn(1.0, 2.0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).toString()
private fun p06(): String =
    try {
        ((1..3).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1 until 3).toString()
private fun p07(): String =
    try {
        ((1 until 3).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (3 downTo 1).toString()
private fun p08(): String =
    try {
        ((3 downTo 1).toString()).toString()
    } catch (e: Exception) {
        "threw"
    }

// (1..3).toList().indices
private fun p09(): String =
    try {
        ((1..3).toList().indices).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.first().first + ps.first().second
private fun p10(): String =
    try {
        (ps.first().first + ps.first().second).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.first().toList()
private fun p11(): String =
    try {
        (ps.first().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// Triple(1, "a", true).toList()
private fun p12(): String =
    try {
        (Triple(1, "a", true).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
