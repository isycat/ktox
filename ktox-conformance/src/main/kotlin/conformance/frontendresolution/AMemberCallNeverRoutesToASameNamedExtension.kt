package conformance.frontendresolution.amembercallneverroutestoasamenamedextension

class Scope {
    fun label(what: String): String = "scope:" + what
}

class Step(val scope: Scope)

fun Step.label(what: String): String = scope.label(what) + " ext:" + what

fun probe(): String = Step(Scope()).label("x")
