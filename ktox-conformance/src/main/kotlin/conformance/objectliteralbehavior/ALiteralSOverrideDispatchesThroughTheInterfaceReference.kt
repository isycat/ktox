package conformance.objectliteralbehavior.aliteralsoverridedispatchesthroughtheinterfacereference

interface Greeter {
    fun greet(): String
}
fun deliver(g: Greeter): String = g.greet()
fun probe(): String {
    val g = object : Greeter {
        override fun greet(): String = "hi"
    }
    return deliver(g) + "/" + g.greet()
}
