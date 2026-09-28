package conformance.languageshapes8.tailrecagcdadeepaccumulatingsumthatmustnotgrowthestackawhile

tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

tailrec fun sumTo(n: Long, acc: Long = 0): Long = if (n == 0L) acc else sumTo(n - 1, acc + n)

fun collatz(n: Int): Int {
    var steps = 0
    var x = n
    while (x != 1) {
        x = if (x % 2 == 0) x / 2 else 3 * x + 1
        steps++
    }
    return steps
}

fun probe(): String = "" + gcd(1071, 462) + "|" + sumTo(100000) + "|" + collatz(27)
