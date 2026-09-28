package conformance.memberoverloadfaces.abarereferencetoanextensionthroughtheimplicitthistakestheext

open class Base

fun Base.f(): String = "ext"

fun f(x: Int): String = "top:" + x

fun Base.g(x: Int): String = "gext:" + x

class V : Base() {
    fun f(s: String): String = "mem:" + s

    fun own(): () -> String = ::f

    fun ownMember(): (String) -> String = ::f

    fun ownG(): (Int) -> String = ::g

    fun ownTop(): (Int) -> String = ::f
}

class W : Base() {
    fun own(): () -> String = ::f

    fun ownTop(): (Int) -> String = ::f
}

fun Base.viaExt(): () -> String = ::f

fun Base.viaExtG(): (Int) -> String = ::g

fun probe(): String =
    V().own()() + " " + V().ownMember()("a") + " " + V().ownG()(3) + " " + V().ownTop()(4) + " " +
        W().own()() + " " + W().ownTop()(5) + " " + V().viaExt()() + " " + V().viaExtG()(6)
