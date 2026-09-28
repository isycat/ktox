package conformance.supertypedelegation.anexplicitoverridewinsoverthedelegate2

interface Greeter {
    fun greet(): String
    fun shout(): String
}

class Loud : Greeter {
    override fun greet(): String = "HI"
    override fun shout(): String = "HEY"
}

class Wrapper(g: Greeter) : Greeter by g {
    override fun shout(): String = "quiet"
}

fun probe(): String {
    val w = Wrapper(Loud())
    return w.shout() + "/" + w.greet()
}
