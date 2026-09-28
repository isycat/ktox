package conformance.abstractpropertyaccess.afieldbackedimplementorreadsthroughtheinterface

interface HasName {
    val name: String
}

class FieldBacked(override val name: String) : HasName

fun readIt(x: HasName): String = x.name

fun probe(): String = readIt(FieldBacked("field"))
