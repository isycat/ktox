package conformance.instancefilters.afilterisinstancetoaddstoitsdestination

fun probe(): String {
    val xs: List<Any> = listOf(1, "a", 2, "b", "a", 2.5)
    val ints = xs.filterIsInstanceTo(mutableListOf<Int>(0))
    val strs = xs.filterIsInstanceTo(mutableSetOf("a", "z"))
    val numbers = xs.filterIsInstanceTo(ArrayList<Number>())
    return "" + ints + strs + numbers + strs.size
}
