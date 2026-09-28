package conformance.emittercalleerule.anoverrideofaninterfacesoperatorinvokewithoutthekeywordisthe

interface Handler {
    operator fun invoke(x: Int): String
}

class Hl : Handler {
    override fun invoke(x: Int): String = "hl:" + x
}

fun call(h: Handler): String = h(7)

fun probe(): String {
    val hl = Hl()
    val h: Handler = Hl()
    return hl(3) + " " + h(4) + " " + call(Hl())
}
