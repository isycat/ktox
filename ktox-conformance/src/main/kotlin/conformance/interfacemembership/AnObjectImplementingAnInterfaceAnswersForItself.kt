package conformance.interfacemembership.anobjectimplementinganinterfaceanswersforitself

interface Marker
object Only : Marker

fun probe(): String {
    val a: Any = Only
    return (a is Marker).toString()
}
