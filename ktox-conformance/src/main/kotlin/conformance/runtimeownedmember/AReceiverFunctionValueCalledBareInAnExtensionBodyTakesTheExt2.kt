package conformance.runtimeownedmember.areceiverfunctionvaluecalledbareinanextensionbodytakestheext2

class Ctx(val n: Int)

fun Ctx.dsl(fn: Ctx.() -> String): String = fn() + "/" + this.fn()

class Host(val ctx: Ctx) {
    fun through(fn: Ctx.() -> String): String = ctx.fn()

    fun withReceiver(fn: Ctx.() -> String): String = Ctx(5).fn()
}

fun probe(): String = Ctx(5).dsl { "n:" + n } + " " + Host(Ctx(7)).through { "h:" + n } + " " + Host(Ctx(1)).withReceiver { "recv:" + n }
