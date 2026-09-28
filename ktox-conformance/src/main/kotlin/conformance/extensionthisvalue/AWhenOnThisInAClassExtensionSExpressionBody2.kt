package conformance.extensionthisvalue.awhenonthisinaclassextensionsexpressionbody2

open class Shape

class Box(val side: Int) : Shape()

fun Shape.area(): Int =
    when (this) {
        is Box -> side * side
        else -> 0
    }

fun probe(): String = "" + Box(3).area() + "," + Shape().area()
