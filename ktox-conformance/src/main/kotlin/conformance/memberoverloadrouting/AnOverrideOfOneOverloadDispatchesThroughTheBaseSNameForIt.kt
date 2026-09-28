package conformance.memberoverloadrouting.anoverrideofoneoverloaddispatchesthroughthebasesnameforit

open class Base {
    open fun f(x: Int): String = "base-int:" + x

    fun f(text: String): String = "base-text:" + text
}

class Sub : Base() {
    override fun f(x: Int): String = "sub-int:" + x
}

fun probe(): String {
    val base = Base()
    val sub = Sub()
    val asBase: Base = Sub()
    return base.f(1) + " " + base.f("x") + " " + sub.f(2) + " " + sub.f("y") + " " +
        asBase.f(3) + " " + asBase.f("z")
}
