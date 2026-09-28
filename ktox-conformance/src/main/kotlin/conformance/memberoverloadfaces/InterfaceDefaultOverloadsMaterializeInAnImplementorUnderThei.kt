package conformance.memberoverloadfaces.interfacedefaultoverloadsmaterializeinanimplementorunderthei

interface I {
    fun f(x: Int): String = "i-int:" + x

    fun f(s: String): String = "i-str:" + s
}

class C : I

class D : I {
    override fun f(x: Int): String = "d-int:" + x
}

fun probe(): String {
    val c = C()
    val d = D()
    val asI: I = D()
    return c.f(1) + " " + c.f("a") + " " + d.f(2) + " " + d.f("b") + " " + asI.f(3) + " " + asI.f("c")
}
