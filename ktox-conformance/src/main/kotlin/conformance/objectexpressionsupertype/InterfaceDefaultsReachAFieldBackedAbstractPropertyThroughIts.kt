package conformance.objectexpressionsupertype.interfacedefaultsreachafieldbackedabstractpropertythroughits

interface Greeter {
    val who: String
    fun greet(): String = "hi " + who
}

class Named(override val who: String) : Greeter

fun probe(): String {
    val g = object : Greeter { override val who: String = "bob" }
    return g.greet() + "/" + Named("amy").greet()
}
