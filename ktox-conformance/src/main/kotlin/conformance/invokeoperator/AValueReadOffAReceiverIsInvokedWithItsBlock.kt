package conformance.invokeoperator.avaluereadoffareceiverisinvokedwithitsblock

open class Base(
    val n: Int,
) {
    operator fun invoke(line: () -> String): String = "b" + n + line()
}

class Sub(
    n: Int,
) : Base(n)

class Holder(
    val sub: Sub,
)

fun probe(): String {
    val h = Holder(Sub(1))
    val there: Holder? = h
    return h.sub { "x" } + (there?.sub { "y" } ?: "none")
}
