package conformance.languageshapes.avarargtakesnonesomeandaspread

fun total(vararg xs: Int): Int {
    var t = 0
    for (x in xs) t += x
    return t
}

fun probe(): String {
    val arr = intArrayOf(1, 2, 3)
    val boxed = arrayOf(1, 2, 3)
    return "" + total() + "|" + total(4) + "|" + total(*arr) + "|" + total(0, *arr, 10) + "|" +
        listOf(0, *boxed, 10).joinToString(",")
}
