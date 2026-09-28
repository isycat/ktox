package conformance.memberoverloadfaces.asubclassoverloadbesideaninheritedmemberdoesnotshadowit

open class B {
    fun f(x: Int): String = "B-int:" + x
}

class S : B() {
    fun f(x: String): String = "S-str:" + x
}

fun probe(): String {
    val s = S()
    val asBase: B = S()
    return s.f(1) + " | " + s.f("a") + " | " + asBase.f(2)
}
