package conformance.identityequality.astructurallyequaldataclassisstillequalbyvalue

data class Box(val n: Int)

fun probe(): String = (Box(1) == Box(1)).toString()
