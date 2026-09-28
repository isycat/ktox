package conformance.objectliteralbody.anexpressionbodiedoverridereturnsitsvalue

interface Greeter {
    fun name(): String
}

fun probe(): String {
    val g = object : Greeter {
        override fun name(): String = "x"
    }
    return g.name()
}
