package conformance.interfacedefaults.anexplicitoverridewinsoverthedefault

interface Greeter {
    fun greet(): String = "default"
}

class Loud : Greeter {
    override fun greet(): String = "LOUD"
}

fun probe(): String = Loud().greet()
