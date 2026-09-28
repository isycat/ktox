package conformance.nestedclass.anestedenumsentryistheenumsnotamemberofavalue

class Outer {
    enum class Kind { FIRST, SECOND }
}

fun probe(): String = "${Outer.Kind.SECOND}"
