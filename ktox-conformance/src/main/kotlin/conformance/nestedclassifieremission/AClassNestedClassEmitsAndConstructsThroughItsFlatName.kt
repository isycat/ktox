package conformance.nestedclassifieremission.aclassnestedclassemitsandconstructsthroughitsflatname

class Outer {
    class Nested(val x: Int)
}

fun probe(): String = "" + Outer.Nested(3).x
