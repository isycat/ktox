package conformance.memberoverloadfaces.abarereferencetoanextensionpropertythroughtheimplicitthistak

open class Base

val Base.p: String
    get() = "prop"

class V : Base() {
    val p: Int = 4

    fun r(): () -> String = ::p
}

class W : Base() {
    fun r(): () -> String = ::p
}

fun Base.viaExt(): () -> String = ::p

fun probe(): String = V().r()() + " " + W().r()() + " " + V().viaExt()() + " " + V().p
