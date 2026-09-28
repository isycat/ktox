package conformance.languageshapes3.agenericstackandgenericfunctionsoverpair

class Stack<T> {
    private val items = mutableListOf<T>()

    fun push(x: T) {
        items.add(x)
    }

    fun pop(): T = items.removeAt(items.size - 1)

    fun peek(): T? = items.lastOrNull()

    fun isEmpty(): Boolean = items.isEmpty()

    val size: Int get() = items.size
}

fun <T> firstAndLast(xs: List<T>): Pair<T, T> = xs.first() to xs.last()

fun <K, V> swap(p: Pair<K, V>): Pair<V, K> = p.second to p.first

fun probe(): String {
    val s = Stack<String>()
    s.push("a")
    s.push("b")
    s.push("c")
    val top = s.pop()
    val (f, l) = firstAndLast(listOf(1, 2, 3))
    val sw = swap("k" to 9)
    return top + s.peek() + s.size + s.isEmpty() + "|" + f + l + "|" + sw.first + sw.second + "|" + Stack<Int>().peek()
}
