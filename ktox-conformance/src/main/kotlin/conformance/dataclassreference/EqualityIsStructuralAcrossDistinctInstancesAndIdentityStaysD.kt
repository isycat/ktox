package conformance.dataclassreference.equalityisstructuralacrossdistinctinstancesandidentitystaysd

data class Point(val x: Int, val y: Int)
fun probe(): String {
    val a = Point(1, 2)
    val b = Point(1, 2)
    val c = Point(9, 9)
    return "${a == b},${a == c},${a === b},${a != c}"
}
