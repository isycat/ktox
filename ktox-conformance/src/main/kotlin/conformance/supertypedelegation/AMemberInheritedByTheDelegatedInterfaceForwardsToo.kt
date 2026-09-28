package conformance.supertypedelegation.amemberinheritedbythedelegatedinterfaceforwardstoo

interface Greeter {
    fun greet(): String
}

interface LoudGreeter : Greeter

class Loud : LoudGreeter {
    override fun greet(): String = "HI"
}

class Wrapper(g: LoudGreeter) : LoudGreeter by g

fun probe(): String = Wrapper(Loud()).greet()
