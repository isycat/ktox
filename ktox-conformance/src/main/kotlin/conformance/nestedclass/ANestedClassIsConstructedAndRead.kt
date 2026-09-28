package conformance.nestedclass.anestedclassisconstructedandread

class Outer {
    class Nested(val n: Int)
}

fun probe(): String = "${Outer.Nested(3).n}"
