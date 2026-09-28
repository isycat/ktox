package conformance.languageshapes7.genericsanoutproduceraninconsumeragenericclasswithagenericme

interface Source<out T> {
    fun next(): T
}

interface Sink<in T> {
    fun put(item: T)
}

class Counter(private var n: Int) : Source<Int> {
    override fun next(): Int {
        n += 1
        return n
    }
}

class Collector<T> : Sink<T> {
    val seen = mutableListOf<String>()
    override fun put(item: T) {
        seen.add(item.toString())
    }
}

class Bag<T> {
    private val items = mutableListOf<T>()
    fun add(item: T): Bag<T> {
        items.add(item)
        return this
    }
    fun get(i: Int): T = items[i]
    fun size(): Int = items.size
    fun <R> mapAll(f: (T) -> R): List<R> = items.map(f)
}

fun <T> drain(source: Source<T>, sink: Sink<T>, count: Int) {
    repeat(count) { sink.put(source.next()) }
}

fun <T> pairUp(a: T, b: T): List<T> where T : Comparable<T>, T : Any = if (a <= b) listOf(a, b) else listOf(b, a)

fun probe(): String {
    val src: Source<Int> = Counter(0)
    val collector = Collector<Int>()
    drain(Counter(10), collector, 3)
    val bag = Bag<String>().add("x").add("yy")
    val lengths = bag.mapAll { it.length }
    val strings = Collector<String>()
    strings.put("s")
    return "" + src.next() + "|" + collector.seen + "|" + bag.size() + bag.get(1) + lengths + "|" + pairUp(3, 1) + pairUp("b", "a") + "|" + collector.seen.size + strings.seen
}
