package conformance.nestedclassifieremission.acompanionnestedclassifierleavestheclassbraces

class Outer {
    companion object {
        class Helper(val v: Int)

        fun make(): Int = Helper(5).v
    }
}

fun probe(): String = "" + Outer.make()
