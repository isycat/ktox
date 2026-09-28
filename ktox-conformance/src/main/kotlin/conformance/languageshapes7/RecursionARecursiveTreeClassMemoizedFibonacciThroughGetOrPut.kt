package conformance.languageshapes7.recursionarecursivetreeclassmemoizedfibonaccithroughgetorput

class Node(val value: Int, val children: List<Node> = emptyList()) {
    fun sum(): Int = value + children.sumOf { it.sum() }
    fun depth(): Int = 1 + (children.maxOfOrNull { it.depth() } ?: 0)
    fun flatten(): List<Int> = listOf(value) + children.flatMap { it.flatten() }
}

val memo = mutableMapOf<Int, Long>()

fun fib(n: Int): Long = if (n < 2) n.toLong() else memo.getOrPut(n) { fib(n - 1) + fib(n - 2) }

fun isEven(n: Int): Boolean = if (n == 0) true else isOdd(n - 1)

fun isOdd(n: Int): Boolean = if (n == 0) false else isEven(n - 1)

fun hanoi(n: Int, from: String, to: String, via: String, moves: MutableList<String>) {
    if (n == 0) return
    hanoi(n - 1, from, via, to, moves)
    moves.add(from + to)
    hanoi(n - 1, via, to, from, moves)
}

fun probe(): String {
    val tree = Node(1, listOf(Node(2, listOf(Node(4))), Node(3)))
    val moves = mutableListOf<String>()
    hanoi(3, "A", "C", "B", moves)
    val fact = (1..10).fold(1L) { acc, i -> acc * i }
    return "" + tree.sum() + tree.depth() + tree.flatten() + "|" + fib(40) + memo.size + "|" + isEven(10) + isOdd(7) + "|" + moves.size + moves.take(3) + "|" + fact
}
