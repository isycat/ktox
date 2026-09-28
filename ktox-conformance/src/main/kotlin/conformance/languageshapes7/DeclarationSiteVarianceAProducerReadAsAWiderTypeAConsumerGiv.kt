package conformance.languageshapes7.declarationsitevarianceaproducerreadasawidertypeaconsumergiv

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

class Collector : Sink<Any> {
    val seen = mutableListOf<String>()
    override fun put(item: Any) {
        seen.add(item.toString())
    }
}

fun <T> drain(source: Source<T>, sink: Sink<T>, count: Int) {
    repeat(count) { sink.put(source.next()) }
}

fun probe(): String {
    val src: Source<Number> = Counter(0)
    val collector = Collector()
    drain(Counter(10), collector, 3)
    val anySink: Sink<String> = collector
    anySink.put("s")
    return "" + src.next() + "|" + collector.seen
}
