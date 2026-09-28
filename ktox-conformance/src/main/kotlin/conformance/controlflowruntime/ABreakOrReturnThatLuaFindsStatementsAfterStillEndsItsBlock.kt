package conformance.controlflowruntime.abreakorreturnthatluafindsstatementsafterstillendsitsblock

fun firstEven(xs: List<Int>): Int {
    var found = -1
    for (x in xs) {
        if (x % 2 != 0) continue
        found = x
        break
    }
    return found
}

fun upTo(xs: List<Int>, stop: Int): Int {
    var sum = 0
    for (x in xs) {
        if (x == stop) {
            break
            sum += 100
        }
        sum += x
    }
    return sum
}

fun early(): Int {
    return 7
    println("unreachable")
}

fun probe(): String = "${firstEven(listOf(1, 3, 4, 6))}|${upTo(listOf(1, 2, 3), 3)}|${early()}"
