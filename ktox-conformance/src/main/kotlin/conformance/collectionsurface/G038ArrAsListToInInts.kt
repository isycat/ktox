package conformance.collectionsurface.g038arraslisttoinints

private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// arr.asList()
private fun p01(): String =
    try {
        (arr.asList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.toMutableList().apply { add(1) }
private fun p02(): String =
    try {
        (arr.toMutableList().apply { add(1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.toSet()
private fun p03(): String =
    try {
        (arr.toSet()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.map { it * 2 }
private fun p04(): String =
    try {
        (arr.map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.map { it * 2 }
private fun p05(): String =
    try {
        (ints.map { it * 2 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.filter { it > 1 }
private fun p06(): String =
    try {
        (arr.filter { it > 1 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.first()
private fun p07(): String =
    try {
        (arr.first()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.last()
private fun p08(): String =
    try {
        (arr.last()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.firstOrNull { it > 5 }
private fun p09(): String =
    try {
        (arr.firstOrNull { it > 5 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.indexOf(1)
private fun p10(): String =
    try {
        (arr.indexOf(1)).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.contains(2)
private fun p11(): String =
    try {
        (arr.contains(2)).toString()
    } catch (e: Exception) {
        "threw"
    }

// 2 in ints
private fun p12(): String =
    try {
        (2 in ints).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
