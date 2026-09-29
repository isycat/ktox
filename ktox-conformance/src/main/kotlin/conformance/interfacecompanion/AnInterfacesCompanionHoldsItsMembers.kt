package conformance.interfacecompanion.aninterfacescompanionholdsitsmembers

interface Contract {
    fun describe(): String

    companion object {
        const val LIMIT = 3

        val names = listOf("a", "b")

        var made = 0

        fun make(v: Int): Contract {
            made += 1
            return Plain(v + LIMIT)
        }
    }
}

class Plain(val v: Int) : Contract {
    override fun describe(): String = "plain" + v + Contract.names.size
}

fun probe(): String {
    val first = Contract.make(1)
    val second = Contract.make(2)
    return first.describe() + "," + second.describe() + "," + Contract.made + "," + Contract.LIMIT + "," + Contract.names
}
