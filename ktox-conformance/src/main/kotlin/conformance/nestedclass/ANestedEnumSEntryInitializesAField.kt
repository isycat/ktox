package conformance.nestedclass.anestedenumsentryinitializesafield

class Outer {
    enum class Kind { FIRST, SECOND }
}

class Owner {
    val kind: Outer.Kind = Outer.Kind.SECOND
}

fun probe(): String = "${Owner().kind}"
