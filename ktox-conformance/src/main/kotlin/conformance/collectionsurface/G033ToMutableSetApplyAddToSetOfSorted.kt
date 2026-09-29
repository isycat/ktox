package conformance.collectionsurface.g033tomutablesetapplyaddtosetofsorted

private val s = setOf(1, 2, 3)

// s.toMutableSet().apply { add(9); remove(1); add(2) }
private fun p01(): String =
    try {
        (s.toMutableSet().apply { add(9); remove(1); add(2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1).add(1)
private fun p02(): String =
    try {
        (mutableSetOf(1).add(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1).add(2)
private fun p03(): String =
    try {
        (mutableSetOf(1).add(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2).remove(2)
private fun p04(): String =
    try {
        (mutableSetOf(1, 2).remove(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2, 3).apply { removeAll(setOf(1, 2)) }
private fun p05(): String =
    try {
        (mutableSetOf(1, 2, 3).apply { removeAll(setOf(1, 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2, 3).apply { retainAll(setOf(1, 2)) }
private fun p06(): String =
    try {
        (mutableSetOf(1, 2, 3).apply { retainAll(setOf(1, 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2, 3).apply { removeAll { it > 1 } }
private fun p07(): String =
    try {
        (mutableSetOf(1, 2, 3).apply { removeAll { it > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2, 3).apply { addAll(listOf(3, 4)) }
private fun p08(): String =
    try {
        (mutableSetOf(1, 2, 3).apply { addAll(listOf(3, 4)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableSetOf(1, 2).apply { this += 3; this -= 1 }
private fun p09(): String =
    try {
        (mutableSetOf(1, 2).apply { this += 3; this -= 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// linkedSetOf(3, 1, 2).toList()
private fun p10(): String =
    try {
        (linkedSetOf(3, 1, 2).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// hashSetOf(1, 1).size
private fun p11(): String =
    try {
        (hashSetOf(1, 1).size).toString()
    } catch (e: Exception) {
        "threw"
    }

// setOf("b", "a").sorted()
private fun p12(): String =
    try {
        (setOf("b", "a").sorted()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
