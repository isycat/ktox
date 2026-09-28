package conformance.interfacedefaults.adefaultmethodreachesanimplementorthatoverridesnothing

interface Greeter {
    val who: String

    fun greet(): String = "hi " + who
}

class Impl(override val who: String) : Greeter

fun probe(): String = Impl("x").greet()
