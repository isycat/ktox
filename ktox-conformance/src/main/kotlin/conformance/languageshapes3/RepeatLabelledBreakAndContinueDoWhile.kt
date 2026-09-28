package conformance.languageshapes3.repeatlabelledbreakandcontinuedowhile

fun probe(): String {
    val sb = StringBuilder()
    repeat(3) { sb.append(it) }
    outer@ for (i in 1..3) {
        for (j in 1..3) {
            if (j == 2) continue@outer
            if (i == 3) break@outer
            sb.append("" + i + j)
        }
    }
    var n = 0
    do {
        n += 2
    } while (n < 5)
    var k = 10
    while (k > 0) {
        k -= 3
        if (k == 4) continue
        sb.append(k)
    }
    return sb.toString() + "|" + n
}
