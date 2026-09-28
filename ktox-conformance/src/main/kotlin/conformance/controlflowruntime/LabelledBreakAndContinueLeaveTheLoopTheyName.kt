package conformance.controlflowruntime.labelledbreakandcontinueleavethelooptheyname

fun probe(): String {
    var a = 0
    outer@ for (x in listOf(1, 2, 3)) {
        for (y in listOf(1, 2, 3)) {
            if (y == 2) continue@outer
            if (x == 3) break@outer
            a += 1
        }
        a += 100
    }
    var b = 0
    rows@ while (b < 10) {
        var i = 0
        while (true) {
            i++
            if (i > 3) break@rows
            b += 4
        }
    }
    var c = 0
    var k = 0
    spin@ do {
        k++
        for (j in 0 until 5) {
            if (j == 1) continue@spin
            c += 10
        }
        c += 1000
    } while (k < 3)
    var d = 0
    same@ for (p in listOf(1, 2)) {
        same@ for (q in listOf(10, 20)) {
            if (q == 20) continue@same
            d += p * q
        }
        d += 1000
    }
    return "$a:$b:$c:$d"
}
