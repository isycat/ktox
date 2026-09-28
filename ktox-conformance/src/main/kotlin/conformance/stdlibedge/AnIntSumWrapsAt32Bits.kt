package conformance.stdlibedge.anintsumwrapsat32bits

fun probe(): String {
    val wrapped = listOf(Int.MAX_VALUE, 1).sum()
    val wrappedOf = listOf(1, 2).sumOf { it * Int.MAX_VALUE }
    val doubles = listOf(1.5, 2.5).sum()
    val longs = listOf(1L, 2L).sum()
    val plain = listOf(1, 2, 3).sum()
    return "${wrapped}|${wrappedOf}|${doubles}|${longs}|${plain}"
}
