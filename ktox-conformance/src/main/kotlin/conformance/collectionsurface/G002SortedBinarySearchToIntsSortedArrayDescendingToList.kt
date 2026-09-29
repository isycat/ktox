package conformance.collectionsurface.g002sortedbinarysearchtointssortedarraydescendingtolist

private val xs = listOf(3, 1, 2)
private val ws = listOf("b", "a", "c")
private val ps = listOf("a" to 1, "b" to 2)
private val arr get() = arrayOf(3, 1, 2)
private val ints get() = intArrayOf(3, 1, 2)

// xs.sorted().binarySearch(0)
private fun p01(): String =
    try {
        (xs.sorted().binarySearch(0)).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 3, 5, 7).binarySearch(5, 1, 3)
private fun p02(): String =
    try {
        (listOf(1, 3, 5, 7).binarySearch(5, 1, 3)).toString()
    } catch (e: Exception) {
        "threw"
    }

// ws.sorted().binarySearch("b")
private fun p03(): String =
    try {
        (ws.sorted().binarySearch("b")).toString()
    } catch (e: Exception) {
        "threw"
    }

// ps.binarySearchBy(2) { it.second }
private fun p04(): String =
    try {
        (ps.binarySearchBy(2) { it.second }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 3, 5).binarySearch { it - 3 }
private fun p05(): String =
    try {
        (listOf(1, 3, 5).binarySearch { it - 3 }).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.reversedArray().toList()
private fun p06(): String =
    try {
        (arr.reversedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.reversedArray().toList()
private fun p07(): String =
    try {
        (ints.reversedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.sliceArray(listOf(2, 0)).toList()
private fun p08(): String =
    try {
        (ints.sliceArray(listOf(2, 0)).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sortedArrayWith(compareBy { -it }).toList()
private fun p09(): String =
    try {
        (arr.sortedArrayWith(compareBy { -it }).toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// arr.sortedArray().toList()
private fun p10(): String =
    try {
        (arr.sortedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.sortedArray().toList()
private fun p11(): String =
    try {
        (ints.sortedArray().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

// ints.sortedArrayDescending().toList()
private fun p12(): String =
    try {
        (ints.sortedArrayDescending().toList()).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
