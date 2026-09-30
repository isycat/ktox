package conformance.arrayfill.afilltakesarange

fun probe(): String {
    val ints = intArrayOf(3, 1, 2, 5)
    ints.fill(7, 1, 3)
    val all = intArrayOf(1, 2)
    all.fill(9)
    val tail = arrayOf("a", "b", "c")
    tail.fill("z", 2)
    val list = mutableListOf(1, 2, 3)
    list.fill(0)
    val none = intArrayOf(1, 2, 3)
    none.fill(8, 2, 2)
    return "" + ints.toList() + all.toList() + tail.toList() + list + none.toList()
}
