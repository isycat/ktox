package conformance.memberoverloadfaces.aboundcallablereferencetoanoverloadedmemberforwardstothatove

class V {
    fun f(x: Int): String = "int:" + x

    fun f(s: String): String = "str:" + s

    fun own(): (Int) -> String = ::f

    fun ownText(): (String) -> String = ::f
}

fun probe(): String {
    val v = V()
    val g: (Int) -> String = v::f
    val h: (String) -> String = v::f
    return g(1) + " " + h("a") + " " + v.own()(2) + " " + v.ownText()("b")
}
