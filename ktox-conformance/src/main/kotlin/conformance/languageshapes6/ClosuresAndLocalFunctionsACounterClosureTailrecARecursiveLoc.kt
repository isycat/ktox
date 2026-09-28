package conformance.languageshapes6.closuresandlocalfunctionsacounterclosuretailrecarecursiveloc

fun counter(): () -> Int {
    var n = 0
    return {
        n += 1
        n
    }
}

tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

fun isEven(x: Int): Boolean = x % 2 == 0

fun twice(f: (Int) -> Int): (Int) -> Int = { f(f(it)) }

fun probe(): String {
    val c = counter()
    c()
    c()
    fun local(x: Int): Int = if (x <= 1) 1 else x * local(x - 1)
    var acc = ""
    listOf(1, 2, 3).forEach { acc += it * 2 }
    val evens = listOf(1, 2, 3, 4).filter(::isEven)
    val add3 = { x: Int -> x + 3 }
    val plus6 = twice(add3)
    val fns = listOf<(Int) -> Int>({ it + 1 }, { it * 10 })
    return "" + c() + "|" + gcd(48, 18) + local(5) + "|" + acc + evens + "|" + plus6(1) + fns.map { it(2) } + "|" + listOf("a", "bb").map(String::length)
}
