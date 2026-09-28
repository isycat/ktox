package conformance.objectexpressionsupertype.theexpressionbodyoverrideregressionstaysgreenontheinstancepa

interface Greeter {
    fun name(): String
    fun shout(): String = name() + "!"
}

fun probe(): String {
    val g = object : Greeter { override fun name(): String = "x" }
    return g.shout()
}
