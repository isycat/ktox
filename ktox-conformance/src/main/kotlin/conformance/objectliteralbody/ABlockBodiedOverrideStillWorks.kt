package conformance.objectliteralbody.ablockbodiedoverridestillworks

interface Greeter {
    fun name(): String
}

fun probe(): String {
    val g = object : Greeter {
        override fun name(): String {
            return "y"
        }
    }
    return g.name()
}
