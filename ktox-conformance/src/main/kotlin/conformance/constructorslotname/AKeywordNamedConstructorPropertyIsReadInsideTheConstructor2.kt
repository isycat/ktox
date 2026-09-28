package conformance.constructorslotname.akeywordnamedconstructorpropertyisreadinsidetheconstructor2

class G(val end: Int, val then: Int = end + 1) {
    val twice = end * 2
    var total = 0

    init {
        total += end + then
    }
}

fun probe(): String = G(3).let { g -> "" + g.twice + "," + g.total + "," + g.then }
