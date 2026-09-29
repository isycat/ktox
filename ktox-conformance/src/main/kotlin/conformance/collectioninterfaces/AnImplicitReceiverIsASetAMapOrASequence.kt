package conformance.collectioninterfaces.animplicitreceiverisasetamaporasequence

fun <T> Sequence<T>.second(): T = drop(1).first()

fun Set<Int>.doubled(): List<Int> = map { it * 2 }

fun Map<String, Int>.names(): List<String> = map { it.key + size }

fun Set<Int>.has(n: Int): Boolean = contains(n) && size > 0 && !isEmpty()

fun <T> Collection<T>.twice(): List<T> = toList() + toList()

fun <T> Iterable<T>.counted(): Int = count()

fun probe(): String {
    val grown = mutableSetOf(1).apply {
        add(1)
        add(2)
    }
    val built = buildSet {
        add(1)
        add(1)
    }
    val sized = with(mutableSetOf(5)) {
        add(6)
        size
    }
    return "" + sequenceOf(1, 2, 3).second() + setOf(1, 2).doubled() + mapOf("a" to 1).names() + setOf(1).has(1) + setOf(1).has(2) +
        grown + built + sized + setOf(1, 2).twice() + listOf(1).twice() + setOf(1, 2).counted() + mapOf(1 to 2).keys.counted()
}
