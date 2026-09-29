package conformance.collectionsurface.g021applyaddtoapplyremovealllistof

private val ms get() = mutableListOf(3, 1, 2)

// ms.apply { add(4) }
private fun p01(): String =
    try {
        (ms.apply { add(4) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { add(0, 9) }
private fun p02(): String =
    try {
        (ms.apply { add(0, 9) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { addAll(listOf(7, 8)) }
private fun p03(): String =
    try {
        (ms.apply { addAll(listOf(7, 8)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.add(5)
private fun p04(): String =
    try {
        (ms.add(5)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.remove(1)
private fun p05(): String =
    try {
        (ms.remove(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.remove(9)
private fun p06(): String =
    try {
        (ms.remove(9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { remove(1) }
private fun p07(): String =
    try {
        (ms.apply { remove(1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.removeAt(0)
private fun p08(): String =
    try {
        (ms.removeAt(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { removeAt(0) }
private fun p09(): String =
    try {
        (ms.apply { removeAt(0) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { removeAll { it > 1 } }
private fun p10(): String =
    try {
        (ms.apply { removeAll { it > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.removeAll(listOf(1, 2))
private fun p11(): String =
    try {
        (ms.removeAll(listOf(1, 2))).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { removeAll(listOf(1, 2)) }
private fun p12(): String =
    try {
        (ms.apply { removeAll(listOf(1, 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
