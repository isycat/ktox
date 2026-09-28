package conformance.languageshapes8.objectexpressionsoneclosingoveraparameterwithprivatestateana

interface Ticker {
    val count: Int

    fun next(): Int
}

fun makeTicker(start: Int): Ticker =
    object : Ticker {
        private var n = start
        override val count: Int get() = n - start

        override fun next(): Int {
            n += 1
            return n
        }
    }

fun probe(): String {
    val c1 = makeTicker(10)
    c1.next()
    c1.next()
    val c2 = makeTicker(0)
    val adder =
        object {
            var total = 0

            fun add(x: Int) {
                total += x
            }
        }
    adder.add(3)
    adder.add(4)
    val byLength =
        object : Comparator<String> {
            override fun compare(a: String, b: String): Int = b.length - a.length
        }
    val sorted = listOf("a", "ccc", "bb").sortedWith(byLength)
    return "" + c1.next() + c1.count + c2.next() + "|" + adder.total + "|" + sorted
}
