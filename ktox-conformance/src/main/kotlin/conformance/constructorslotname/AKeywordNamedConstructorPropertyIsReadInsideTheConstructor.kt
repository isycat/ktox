package conformance.constructorslotname.akeywordnamedconstructorpropertyisreadinsidetheconstructor

class G(val end: Int, val then: Int = end + 1) {
    val twice = end * 2
    var total = 0

    init {
        total += end + then
    }
}

fun probe(): String {
    val g = G(3, 4)
    return "" + g.twice + "," + g.total + "," + g.then
}
