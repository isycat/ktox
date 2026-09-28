package conformance.supertypedelegation.adelegatedmethodanswersthroughthedelegate

interface Greeter {
    fun greet(): String
}

class Loud : Greeter {
    override fun greet(): String = "HI"
}

class Wrapper(g: Greeter) : Greeter by g

fun probe(): String = Wrapper(Loud()).greet()
