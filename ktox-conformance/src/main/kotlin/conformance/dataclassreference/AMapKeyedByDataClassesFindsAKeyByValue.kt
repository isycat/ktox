package conformance.dataclassreference.amapkeyedbydataclassesfindsakeybyvalue

data class Point(val x: Int, val y: Int)

fun probe(): String {
    val counts: MutableMap<Point, Int> = mutableMapOf()
    counts[Point(1, 2)] = 1
    counts[Point(1, 2)] = 2
    counts[Point(3, 4)] = 5
    return "" + counts.size + "|" + counts.containsKey(Point(1, 2)) + "|" + counts[Point(1, 2)]
}
