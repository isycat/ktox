package conformance.nestedclassifieremission.acompanionconstantconstructinganestedsiblingbindsitfirst

class Outer {
    companion object {
        val DEFAULT = Nested(1)
    }

    class Nested(val v: Int)
}

fun probe(): String = "" + Outer.DEFAULT.v
