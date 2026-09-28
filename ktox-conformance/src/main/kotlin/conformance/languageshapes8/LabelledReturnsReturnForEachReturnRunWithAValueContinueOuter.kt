package conformance.languageshapes8.labelledreturnsreturnforeachreturnrunwithavaluecontinueouter

fun localFind(xs: List<Int>): Int {
    xs.forEach { if (it > 2) return it }
    return -1
}

fun probe(): String {
    val out = mutableListOf<Int>()
    listOf(1, 2, 3, 4, 5).forEach {
        if (it == 3) return@forEach
        out.add(it)
    }
    val found =
        run {
            listOf(1, 2, 3).forEach { if (it == 2) return@run "found" }
            "none"
        }
    val names = listOf("a", "bb", "ccc").mapIndexedNotNull { i, s -> if (i == 1) null else s + i }
    var total = 0
    outer@ for (i in 1..3) {
        for (j in 1..3) {
            if (j == 2) continue@outer
            total += i * j
        }
    }
    return "" + out + found + names + total + localFind(listOf(1, 5, 7)) + localFind(listOf(1))
}
