package conformance.abstractpropertyaccess.anabstractclasspropertyreadsthroughthebasetype

abstract class Named {
    abstract val name: String
}

class FieldBacked(override val name: String) : Named()

class GetterBacked(private val n: String) : Named() {
    override val name: String get() = n
}

fun readIt(x: Named): String = x.name

fun probe(): String = readIt(FieldBacked("f")) + "/" + readIt(GetterBacked("g"))
