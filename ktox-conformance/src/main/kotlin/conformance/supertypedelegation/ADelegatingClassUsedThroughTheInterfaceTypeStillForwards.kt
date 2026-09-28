package conformance.supertypedelegation.adelegatingclassusedthroughtheinterfacetypestillforwards

interface Greeter {
    fun greet(): String
}

class Loud : Greeter {
    override fun greet(): String = "HI"
}

class Wrapper(g: Greeter) : Greeter by g

fun useIt(x: Greeter): String = x.greet()

fun probe(): String = useIt(Wrapper(Loud()))
