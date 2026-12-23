package conformance.invokeoperator.anobjectheldasaninterfaceisinvoked

interface Say {
    val n: Int

    operator fun invoke(line: () -> String): String = "i" + n + line()
}

object Named : Say {
    override val n: Int = 7
}

class Scope(
    val tag: String,
)

fun sequence(block: Scope.() -> String): String = Scope("s").block()

class Quest {
    private val named: Say = Named
    private val literal: Say =
        object : Say {
            override val n: Int = 9
        }

    val a = sequence { named { "x" } + literal { "y" } + tag }
}

fun probe(): String = Quest().a
