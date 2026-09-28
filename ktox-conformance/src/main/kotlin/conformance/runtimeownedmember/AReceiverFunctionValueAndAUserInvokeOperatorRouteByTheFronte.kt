package conformance.runtimeownedmember.areceiverfunctionvalueandauserinvokeoperatorroutebythefronte

class Doubler {
    operator fun invoke(x: Int): String = "twice:" + (x * 2)
}

class Ctx(val n: Int)

class Host {
    fun withReceiver(fn: Ctx.() -> String): String = Ctx(5).fn()

    fun plain(fn: (Int) -> String): String = fn(6)
}

fun probe(): String {
    val d = Doubler()
    val h = Host()
    return d(3) + " " + h.withReceiver { "recv:" + n } + " " + h.plain { "arg:" + it } + " " + d.invoke(4)
}
