package conformance.interfacemembership.aninterfaceinheritedthroughasuperclasscounts

interface Marker
open class Base : Marker
class Sub : Base()

fun probe(): String {
    val a: Any = Sub()
    return (a is Marker).toString()
}
