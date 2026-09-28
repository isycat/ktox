package conformance.languageshapes2.aninterfacedefaultandadelegationby

interface Greeter {
    val name: String

    fun greet(): String = "hi " + name

    fun shout(): String
}

class Loud(override val name: String) : Greeter {
    override fun shout(): String = greet().uppercase()
}

class Wrapped(inner: Greeter) : Greeter by inner

fun probe(): String {
    val loud = Loud("bo")
    val wrapped = Wrapped(loud)
    return loud.greet() + "|" + loud.shout() + "|" + wrapped.greet() + "|" + wrapped.shout() + "|" + wrapped.name
}
