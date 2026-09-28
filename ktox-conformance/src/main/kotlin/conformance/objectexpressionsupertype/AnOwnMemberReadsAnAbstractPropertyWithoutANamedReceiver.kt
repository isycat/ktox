package conformance.objectexpressionsupertype.anownmemberreadsanabstractpropertywithoutanamedreceiver

interface Greeter {
    val who: String
    fun greet(): String = "hi " + who
}

class Named(override val who: String) : Greeter

fun probe(): String {
    val g = object : Greeter {
        override val who: String = "bob"
        fun own(): String = "own:" + who
    }
    return g.own() + "/" + Named("x").greet()
}
