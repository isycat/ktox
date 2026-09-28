package conformance.nestedclassifieremission.twolevelsofnestingconstructthroughtheinnermostname

class A {
    class B {
        class C(val v: Int)
    }
}

fun probe(): String = "" + A.B.C(4).v
