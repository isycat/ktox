package conformance.abstractpropertyaccess.bothbackingsanswerthesamereadsite

interface HasName {
    val name: String
}

class FieldBacked(override val name: String) : HasName

class GetterBacked(private val n: String) : HasName {
    override val name: String get() = n
}

fun readIt(x: HasName): String = x.name

fun probe(): String {
    val all = listOf(FieldBacked("a"), GetterBacked("b"))
    return all.joinToString("/") { readIt(it) }
}
