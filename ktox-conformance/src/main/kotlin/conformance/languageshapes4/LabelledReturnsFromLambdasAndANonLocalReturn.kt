package conformance.languageshapes4.labelledreturnsfromlambdasandanonlocalreturn

fun probe(): String {
    val sb = StringBuilder()
    listOf(1, 2, 3, 4).forEach {
        if (it == 2) return@forEach
        sb.append(it)
    }
    val mapped = listOf(1, 2, 3).map { n ->
        if (n == 2) return@map 0
        n * 10
    }
    var found = -1
    run loop@{
        listOf(5, 6, 7).forEach { n ->
            if (n == 6) {
                found = n
                return@loop
            }
        }
    }
    fun firstNegative(xs: List<Int>): Int {
        xs.forEach { if (it < 0) return it }
        return 0
    }
    return sb.toString() + "|" + mapped.joinToString(",") + "|" + found + "|" + firstNegative(listOf(1, -2, -3)) + firstNegative(listOf(1))
}
