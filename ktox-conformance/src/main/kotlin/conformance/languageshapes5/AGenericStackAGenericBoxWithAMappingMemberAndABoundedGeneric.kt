package conformance.languageshapes5.agenericstackagenericboxwithamappingmemberandaboundedgeneric

class Stack<T> {
    private val items = mutableListOf<T>()

    fun push(v: T) {
        items.add(v)
    }

    fun pop(): T = items.removeAt(items.size - 1)

    fun peek(): T? = items.lastOrNull()

    val size: Int get() = items.size

    fun isEmpty() = items.isEmpty()
}

class Box<T>(val value: T) {
    fun <R> map(f: (T) -> R): Box<R> = Box(f(value))

    override fun toString(): String = "Box(" + value + ")"
}

fun <T : Comparable<T>> maxOf3(a: T, b: T, c: T): T = if (a >= b && a >= c) a else if (b >= c) b else c

fun probe(): String {
    val s = Stack<String>()
    s.push("a")
    s.push("b")
    s.push("c")
    val popped = s.pop()
    val b = Box(21).map { it * 2 }.map { "n" + it }
    return popped + s.peek() + s.size + s.isEmpty() + "|" + b + "|" + maxOf3(3, 9, 5) + maxOf3("pear", "apple", "fig") + "|" + Box(1.5).value
}
