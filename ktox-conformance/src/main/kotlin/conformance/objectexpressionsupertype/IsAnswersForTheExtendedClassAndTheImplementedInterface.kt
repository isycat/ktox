package conformance.objectexpressionsupertype.isanswersfortheextendedclassandtheimplementedinterface

interface Marker

open class Base(val n: Int)

fun probe(): String {
    val m: Any = object : Marker {}
    val b: Any = object : Base(1) {}
    return "${m is Marker}/${b is Base}/${b is Marker}"
}
