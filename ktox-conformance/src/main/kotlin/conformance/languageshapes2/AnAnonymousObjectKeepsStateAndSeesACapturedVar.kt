package conformance.languageshapes2.ananonymousobjectkeepsstateandseesacapturedvar

interface Counter {
    fun next(): Int
}

fun probe(): String {
    var base = 10
    val counter =
        object : Counter {
            var calls = 0

            override fun next(): Int {
                calls += 1
                return base + calls
            }
        }
    val first = counter.next()
    base = 20
    return "" + first + "|" + counter.next() + "|" + counter.calls
}
