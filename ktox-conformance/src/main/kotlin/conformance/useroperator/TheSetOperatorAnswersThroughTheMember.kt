package conformance.useroperator.thesetoperatoranswersthroughthemember

class Slots {
    var first: Int = 0
    var second: Int = 0

    operator fun set(i: Int, v: Int) {
        if (i == 0) first = v else second = v
    }
}

fun probe(): String {
    val s = Slots()
    s[0] = 4
    s[1] = 5
    return "" + s.first + s.second
}
