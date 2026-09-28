package conformance.nulltypedshapes.amapwhosevaluetypeisonlynull

fun probe(): String {
    val m = mapOf(1 to null)
    return m.toString() + "|" + m.size + "|" + (m[1] == null)
}
