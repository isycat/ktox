package conformance.objectexpressionsupertype.anaccessorbodiedpropertymemberanswersthroughitsaccessor

interface Greeter {
    val who: String
    fun greet(): String = "hi " + who
}

fun probe(): String {
    var calls = 0
    val g = object : Greeter { override val who: String get() = "bob" + (++calls) }
    return g.greet() + "/" + g.who
}
