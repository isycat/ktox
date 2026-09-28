package conformance.interfacemembership.asafecasttoaninterfacekeepsthevalueornulls

interface Marker {
    val tag: String
}
class Impl : Marker {
    override val tag: String = "t"
}
class Other

fun probe(): String {
    val a: Any = Impl()
    val b: Any = Other()
    return ((a as? Marker)?.tag ?: "none") + "/" + ((b as? Marker)?.tag ?: "none")
}
