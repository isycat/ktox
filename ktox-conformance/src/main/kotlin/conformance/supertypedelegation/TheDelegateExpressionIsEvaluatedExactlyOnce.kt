package conformance.supertypedelegation.thedelegateexpressionisevaluatedexactlyonce

interface Greeter {
    fun greet(): String
}

class Loud : Greeter {
    override fun greet(): String = "HI"
}

var built = 0

fun make(): Greeter {
    built += 1
    return Loud()
}

class Wrapper : Greeter by make()

fun probe(): String {
    val w = Wrapper()
    w.greet()
    w.greet()
    return built.toString()
}
