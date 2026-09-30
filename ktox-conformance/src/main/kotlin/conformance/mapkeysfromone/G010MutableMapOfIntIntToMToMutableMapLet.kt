package conformance.mapkeysfromone.g010mutablemapofintinttomtomutablemaplet

private val m = mapOf(1 to 10, 2 to 20)

// run { val t = mutableMapOf<Int, Int>(); for (i in 1..3) t[i] = i * 10; "" + (0 in t) + (1 in t) + (10 in t) + (t - 1) + (t + (4 to 40)) + t.size }
private fun p01(): String =
    try {
        (run { val t = mutableMapOf<Int, Int>(); for (i in 1..3) t[i] = i * 10; "" + (0 in t) + (1 in t) + (10 in t) + (t - 1) + (t + (4 to 40)) + t.size }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val t = HashMap<Int, Int>(); t[1] = 10; t[2] = 20; "" + (1 in t) + (10 in t) + (t - 1) }
private fun p02(): String =
    try {
        (run { val t = HashMap<Int, Int>(); t[1] = 10; t[2] = 20; "" + (1 in t) + (10 in t) + (t - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// run { val t = LinkedHashMap<Int, Int>(); t[1] = 10; t[2] = 20; "" + (2 in t) + (20 in t) + (t - 2) }
private fun p03(): String =
    try {
        (run { val t = LinkedHashMap<Int, Int>(); t[1] = 10; t[2] = 20; "" + (2 in t) + (20 in t) + (t - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 2, 3).associateWith { it * 10 }.let { "" + (2 in it) + (10 in it) + (it - 1) }
private fun p04(): String =
    try {
        (listOf(1, 2, 3).associateWith { it * 10 }.let { "" + (2 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(10, 20, 30).associateBy { it / 10 }.let { "" + (3 in it) + (30 in it) + (it - 3) }
private fun p05(): String =
    try {
        (listOf(10, 20, 30).associateBy { it / 10 }.let { "" + (3 in it) + (30 in it) + (it - 3) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(10, 20).associate { it / 10 to it }.let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p06(): String =
    try {
        (listOf(10, 20).associate { it / 10 to it }.let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(10, 20).associateTo(mutableMapOf()) { it / 10 to it }.let { "" + (1 in it) + (20 in it) + (it - 2) }
private fun p07(): String =
    try {
        (listOf(10, 20).associateTo(mutableMapOf()) { it / 10 to it }.let { "" + (1 in it) + (20 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 2, 2, 3).groupBy { it }.let { "" + (2 in it) + (it[2]) + (it - 1) }
private fun p08(): String =
    try {
        (listOf(1, 2, 2, 3).groupBy { it }.let { "" + (2 in it) + (it[2]) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1, 2, 2, 3).groupingBy { it }.eachCount().let { "" + (2 in it) + (1 in it) + (it - 2) }
private fun p09(): String =
    try {
        (listOf(1, 2, 2, 3).groupingBy { it }.eachCount().let { "" + (2 in it) + (1 in it) + (it - 2) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1 to 10, 2 to 20).toMap().let { "" + (2 in it) + (20 in it) + (it - 1) }
private fun p10(): String =
    try {
        (listOf(1 to 10, 2 to 20).toMap().let { "" + (2 in it) + (20 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// listOf(1 to 10, 2 to 20).toMap(mutableMapOf()).let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p11(): String =
    try {
        (listOf(1 to 10, 2 to 20).toMap(mutableMapOf()).let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

// m.toMutableMap().let { "" + (1 in it) + (10 in it) + (it - 1) }
private fun p12(): String =
    try {
        (m.toMutableMap().let { "" + (1 in it) + (10 in it) + (it - 1) }).toString()
    } catch (e: Exception) {
        "threw"
    }

fun probe(): String =
    listOf(p01(), p02(), p03(), p04(), p05(), p06(), p07(), p08(), p09(), p10(), p11(), p12()).joinToString("\n")
