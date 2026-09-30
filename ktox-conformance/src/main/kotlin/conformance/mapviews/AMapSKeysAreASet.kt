package conformance.mapviews.amapskeysareaset

fun held(
    keys: Set<Int>,
    k: Int,
): Boolean = k in keys

fun count(keys: Collection<Int>): Int = keys.size

fun through(keys: Iterable<Int>): Int = keys.sumOf { it }

fun probe(): String {
    val m = mutableMapOf(1 to "a", 2 to "b", 3 to "c")
    val ks: Set<Int> = m.keys
    val vs: Collection<String> = m.values
    val es = m.entries
    return "" + held(m.keys, 2) + held(m.keys, 9) + (2 in m.keys) + m.keys.contains(3) + m.keys.size + count(m.keys) +
        through(m.keys) + m.keys.filter { it > 1 } + m.keys.map { it * 10 } + m.keys.first() + m.keys.isEmpty() +
        m.keys.joinToString("-") + (m.keys == setOf(1, 2, 3)) + m.keys.intersect(setOf(2, 3, 4)) + m.keys.toList() +
        ks + ks.size + (3 in ks) + vs + vs.size + m.values.sum { it.length } + m.values.joinToString() + es.size +
        es.first().key + es.map { it.value } + m.keys.sorted() + m.keys.maxOrNull() + m.keys.any { it == 2 } +
        m.keys.minus(1) + (m.keys - setOf(2)) + m.keys.toMutableSet().also { it.add(9) } + m.keys.count { it > 1 }
}

private fun Collection<String>.sum(of: (String) -> Int): Int = this.sumOf(of)
