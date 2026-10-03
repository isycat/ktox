package conformance.sequencebuilders.asequencebuilderyieldsonlywhatisasked

var steps = 0

fun fib(): Sequence<Int> =
    sequence {
        var a = 0
        var b = 1
        while (true) {
            steps++
            yield(a)
            val t = a + b
            a = b
            b = t
        }
    }

fun probe(): String {
    val first = sequence {
        yield(1)
        yieldAll(listOf(2, 3))
        yieldAll(sequenceOf(4))
        yield(5)
    }.toList()
    val taken = fib().take(6).toList()
    val lazy = steps
    val evens = fib().filter { it % 2 == 0 }.take(3).toList()
    val nullable = sequence<String?> {
        yield(null)
        yield("x")
    }.toList()
    return "" + first + taken + lazy + evens + nullable
}
