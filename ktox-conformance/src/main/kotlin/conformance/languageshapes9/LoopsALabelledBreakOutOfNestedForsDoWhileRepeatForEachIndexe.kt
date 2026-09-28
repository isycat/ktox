package conformance.languageshapes9.loopsalabelledbreakoutofnestedforsdowhilerepeatforeachindexe

fun probe(): String {
    val found = StringBuilder()
    outer@ for (i in 1..4) {
        for (j in 1..4) {
            if (i * j == 6) {
                found.append("" + i + j)
                break@outer
            }
        }
    }
    var k = 0
    do {
        k += 3
    } while (k < 10)
    var reps = 0
    repeat(4) { reps += it }
    val indexed = StringBuilder()
    listOf("a", "b").forEachIndexed { i, s -> indexed.append(s + i) }
    val wi = listOf("x", "y").withIndex().joinToString(",") { (i, v) -> v + i }
    val entries = StringBuilder()
    for ((key, value) in mapOf("p" to 1, "q" to 2)) entries.append(key + value)
    val chars = StringBuilder()
    for (ch in "hey") chars.append(ch.uppercaseChar())
    val stepped = StringBuilder()
    for (i in 0 until 10 step 3) stepped.append(i)
    var a = 0
    var b = 10
    while (a < b && b - a > 2) {
        a += 2
        b -= 1
    }
    return "" + found + "|" + k + reps + indexed + wi + entries + chars + stepped + "|" + a + b
}
