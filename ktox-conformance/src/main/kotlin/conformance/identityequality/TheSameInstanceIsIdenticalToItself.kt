package conformance.identityequality.thesameinstanceisidenticaltoitself

class Box(val n: Int)

fun probe(): String {
    val a = Box(1)
    val b = a
    return (a === b).toString()
}
