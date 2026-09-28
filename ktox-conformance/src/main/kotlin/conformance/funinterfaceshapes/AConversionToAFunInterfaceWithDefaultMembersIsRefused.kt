package conformance.funinterfaceshapes.aconversiontoafuninterfacewithdefaultmembersisrefused

fun interface Greeter {
    fun greet(name: String): String

    fun twice(name: String): String = greet(name) + greet(name)
}

fun probe(): String = Greeter { name -> "hi " + name }.twice("bo")
