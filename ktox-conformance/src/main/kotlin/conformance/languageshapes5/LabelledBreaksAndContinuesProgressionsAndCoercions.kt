package conformance.languageshapes5.labelledbreaksandcontinuesprogressionsandcoercions

fun probe(): String {
    var found = ""
    outer@ for (i in 1..5) {
        for (j in 1..5) {
            if (i * j == 12) {
                found = "" + i + "x" + j
                break@outer
            }
            if (j > i) continue@outer
        }
    }
    var count = 0
    loop@ while (true) {
        count++
        if (count >= 3) break@loop
    }
    val down = (10 downTo 1 step 3).joinToString(",")
    val until = (0 until 4).map { it * it }.joinToString(",")
    return found + "|" + count + "|" + down + "|" + until + "|" + (7 in 1..10) + (11 in 1..10) + "|" + 15.coerceIn(0, 10) + "," + (-3).coerceAtLeast(0) + "," + 3.coerceAtMost(2)
}
