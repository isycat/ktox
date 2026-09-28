package conformance.languageshapes7.loopsrepeatdowhilewhilewithbreakalabelledbreakoutofawhendown

fun probe(): String {
    var acc = ""
    repeat(3) { acc += it }
    var n = 0
    do {
        n += 2
    } while (n < 7)
    var i = 10
    var steps = 0
    while (i > 0) {
        i -= 3
        steps += 1
        if (steps > 5) break
    }
    var found = -1
    search@ for (row in 0 until 3) {
        for (col in 0 until 3) {
            when {
                row * col == 2 -> {
                    found = row * 10 + col
                    break@search
                }
                col > row -> continue@search
            }
        }
    }
    var collected = ""
    for (k in 5 downTo 1 step 2) collected += k
    val evens = (1..10).filter { it % 2 == 0 }.map { it * it }
    var idx = 0
    val squares = mutableListOf<Int>()
    while (true) {
        idx += 1
        if (idx % 2 == 1) continue
        if (idx > 6) break
        squares.add(idx * idx)
    }
    return acc + "|" + n + steps + i + "|" + found + "|" + collected + "|" + evens + squares
}
