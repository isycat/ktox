package conformance.interfacemembership.anischeckagainstanimplementedinterfaceistrue

interface Marker
class Impl : Marker
class Other

fun probe(): String {
    val a: Any = Impl()
    val b: Any = Other()
    return (a is Marker).toString() + "/" + (b is Marker).toString()
}
