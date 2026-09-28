package conformance.interfacedefaults.adefaultwhosebodyreadsaninterfacememberanswersonanobject

interface Greeter {
    val who: String

    fun greet(): String = "hi " + who
}

object Only : Greeter {
    override val who: String = "o"
}

fun probe(): String = Only.greet()
