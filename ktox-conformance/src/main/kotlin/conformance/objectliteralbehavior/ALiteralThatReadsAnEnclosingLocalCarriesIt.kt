package conformance.objectliteralbehavior.aliteralthatreadsanenclosinglocalcarriesit

interface Greeter {
    fun greet(): String
}
fun make(): Greeter {
    val salutation = "yo"
    return object : Greeter {
        override fun greet(): String = salutation
    }
}
fun probe(): String = make().greet()
