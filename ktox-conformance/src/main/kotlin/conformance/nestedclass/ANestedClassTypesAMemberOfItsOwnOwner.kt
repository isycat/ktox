package conformance.nestedclass.anestedclasstypesamemberofitsownowner

class Outer {
    class Nested(val n: Int)
}

class Owner {
    val seat: Outer.Nested = Outer.Nested(5)
}

fun probe(): String = "${Owner().seat.n}"
