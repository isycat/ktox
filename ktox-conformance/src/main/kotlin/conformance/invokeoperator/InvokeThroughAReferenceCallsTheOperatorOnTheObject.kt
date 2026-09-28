package conformance.invokeoperator.invokethroughareferencecallstheoperatorontheobject

class Multiplier(
    val factor: Int,
) {
    operator fun invoke(x: Int): Int = x * factor
}

class Greeter {
    operator fun invoke(): String = "hi"
}

fun apply(f: Multiplier, x: Int): Int = f(x)

fun probe(): String {
    val triple = Multiplier(3)
    val greet = Greeter()
    return "" + triple(5) + "|" + apply(triple, 7) + "|" + greet()
}
