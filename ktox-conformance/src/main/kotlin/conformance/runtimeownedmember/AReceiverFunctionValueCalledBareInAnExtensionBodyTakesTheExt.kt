package conformance.runtimeownedmember.areceiverfunctionvaluecalledbareinanextensionbodytakestheext

class Ctx(val n: Int)

fun Ctx.dsl(fn: Ctx.() -> String): String = fn() + "/" + this.fn()

class Host(val ctx: Ctx) {
    fun through(fn: Ctx.() -> String): String = ctx.fn()
}

fun probe(): String = Ctx(5).dsl { "n:" + n } + " " + Host(Ctx(7)).through { "h:" + n }
