package conformance.collectionreference.listsofdataclassescomparetheirelementsbyvalue

data class Point(val x: Int, val y: Int)

fun probe(): String {
    val same = listOf(Point(1, 2)) == listOf(Point(1, 2))
    val different = listOf(Point(1, 2)) == listOf(Point(2, 1))
    return "" + same + "|" + different
}
