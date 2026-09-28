package conformance.dataclassreference.asetofdataclasseskeepsoneofeachvalue

data class Point(val x: Int, val y: Int)
fun probe(): String {
    val seen: MutableSet<Point> = mutableSetOf()
    seen.add(Point(1, 2))
    val again = seen.add(Point(1, 2))
    seen.add(Point(3, 4))
    return "${seen.size},$again,${Point(3, 4) in seen}"
}
