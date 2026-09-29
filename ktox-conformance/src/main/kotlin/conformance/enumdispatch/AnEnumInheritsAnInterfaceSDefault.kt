package conformance.enumdispatch.anenuminheritsaninterfacesdefault

interface Greeter {
    fun who(): String

    fun greet(): String = "hi " + who()

    fun twice(): String = greet() + greet()
}

enum class Guest : Greeter {
    ANN,
    BOB,
    ;

    override fun who(): String = name.lowercase()
}

fun probe(): String {
    val greeter: Greeter = Guest.BOB
    return Guest.ANN.greet() + "|" + greeter.twice() + "|" + Guest.entries.joinToString(",") { it.greet() }
}
