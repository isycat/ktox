package conformance.abstractpropertyaccess.agetterbackedimplementorreadsthroughtheinterface

interface HasName {
    val name: String
}

class GetterBacked(private val n: String) : HasName {
    override val name: String get() = n
}

fun readIt(x: HasName): String = x.name

fun probe(): String = readIt(GetterBacked("getter"))
