package conformance.languageshapes2.alocalfunctionandaclosuremutateacapturedvar

fun probe(): String {
    var count = 0
    fun bump(by: Int): Int {
        count += by
        return count
    }
    val add = { n: Int -> count += n }
    bump(2)
    add(3)
    listOf(1, 2).forEach { count += it }
    return "" + count + "|" + bump(0)
}
