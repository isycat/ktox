package conformance.emittercalleerule.anoverrideofaninterfacesoperatorinvokewithoutthekeywordrides

interface Handler {
    operator fun invoke(x: Int): String
}

interface Adder {
    operator fun plus(other: Int): Int
}

class Hl : Handler {
    override fun invoke(x: Int): String = "hl:" + x
}

class Num(val n: Int) : Adder {
    override fun plus(other: Int): Int = n + other
}

fun call(h: Handler): String = h(7)

fun probe(): String {
    val hl = Hl()
    val h: Handler = Hl()
    return hl(3) + " " + h(4) + " " + call(Hl()) + " " + (Num(1) + 2)
}
