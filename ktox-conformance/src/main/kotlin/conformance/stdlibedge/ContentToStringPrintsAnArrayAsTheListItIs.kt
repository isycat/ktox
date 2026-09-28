package conformance.stdlibedge.contenttostringprintsanarrayasthelistitis

fun probe(): String {
    val ints = intArrayOf(3, 1, 2).contentToString()
    val strs = arrayOf("a", "b").contentToString()
    val empty = intArrayOf().contentToString()
    val nested = arrayOf(intArrayOf(1), intArrayOf()).contentDeepToString()
    return "${ints}|${strs}|${empty}|${nested}"
}
