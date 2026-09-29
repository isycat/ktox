package conformance.collectionsurface.g022applyretainalltoapplysortby

private val ms get() = mutableListOf(3, 1, 2)

// ms.apply { retainAll { it > 1 } }
private fun p01(): String =
    try {
        (ms.apply { retainAll { it > 1 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { retainAll(listOf(1, 2)) }
private fun p02(): String =
    try {
        (ms.apply { retainAll(listOf(1, 2)) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.removeFirst()
private fun p03(): String =
    try {
        (ms.removeFirst()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.removeLast()
private fun p04(): String =
    try {
        (ms.removeLast()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.removeFirstOrNull()
private fun p05(): String =
    try {
        (ms.removeFirstOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// mutableListOf<Int>().removeLastOrNull()
private fun p06(): String =
    try {
        (mutableListOf<Int>().removeLastOrNull()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { removeIf { it == 3 } }
private fun p07(): String =
    try {
        (ms.apply { removeIf { it == 3 } }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { clear() }
private fun p08(): String =
    try {
        (ms.apply { clear() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.set(0, 9)
private fun p09(): String =
    try {
        (ms.set(0, 9)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { this[1] = 7 }
private fun p10(): String =
    try {
        (ms.apply { this[1] = 7 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { sort() }
private fun p11(): String =
    try {
        (ms.apply { sort() }).toString()
    } catch (e: Exception) {
        "threw"
    }

// ms.apply { sortBy { -it } }
private fun p12(): String =
    try {
        (ms.apply { sortBy { -it } }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
