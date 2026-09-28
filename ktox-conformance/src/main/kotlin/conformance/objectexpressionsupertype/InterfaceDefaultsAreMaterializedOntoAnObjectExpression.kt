package conformance.objectexpressionsupertype.interfacedefaultsarematerializedontoanobjectexpression

interface Greeter {
    val who: String
    fun greet(): String = "hi " + who
}

fun probe(): String {
    val g = object : Greeter { override val who: String = "bob" }
    return g.greet()
}
