package conformance.invokeoperator.ablockinvokesthevaluesitsclassholds

open class Base(
    val n: Int,
) {
    operator fun invoke(line: () -> String): String = "b" + n + line()
}

class Sub(
    n: Int,
) : Base(n)

interface Say {
    val n: Int

    operator fun invoke(line: () -> String): String = "i" + n + line()
}

class Impl(
    override val n: Int,
) : Say

class Ref(
    val n: Int,
) {
    operator fun invoke(
        times: Int,
        line: () -> String,
    ): String = "r" + n * times + line()
}

class Scope(
    val tag: String,
)

fun sequence(block: Scope.() -> String): String = Scope("s").block()

/** A block with a receiver of its own invokes what the class around it holds: each value's invoke, inherited or its own, given its block. */
class Quest {
    private val ref = Ref(1)
    private val base: Base = Sub(2)
    private val sub = Sub(3)
    private val say: Say = Impl(4)
    private val impl = Impl(5)

    val a = sequence { ref(1) { "u" } + ref(3) { "v" } + base { "w" } + sub { "x" } + say { "y" } + impl { "z" } + tag }
}

fun probe(): String = Quest().a
