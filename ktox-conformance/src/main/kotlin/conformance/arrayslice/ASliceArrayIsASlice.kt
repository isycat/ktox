package conformance.arrayslice.aslicearrayisaslice

fun probe(): String {
    val arr = arrayOf(3, 1, 2, 5)
    val byRange = arr.sliceArray(0..1).toList()
    val byIndices = arr.sliceArray(listOf(3, 0)).toList()
    val ints = intArrayOf(7, 8, 9)
    val tail = ints.sliceArray(1 until 3).toList()
    val none = ints.sliceArray(1..0).toList()
    val chars = charArrayOf('a', 'b', 'c').sliceArray(setOf(2)).toList()
    val asList = listOf(4, 5, 6).slice(1..2)
    return "" + byRange + byIndices + tail + none + chars + asList + arr.sliceArray(2..3).size
}
