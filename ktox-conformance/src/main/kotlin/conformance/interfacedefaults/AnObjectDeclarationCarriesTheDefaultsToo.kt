package conformance.interfacedefaults.anobjectdeclarationcarriesthedefaultstoo

interface Greeter {
    fun greet(): String = "hi"
}

object Only : Greeter

fun probe(): String = Only.greet()
