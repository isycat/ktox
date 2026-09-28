package conformance.extensionthisvalue.awhenonthisinaclassextensionsexpressionbody

open class Shape

class Box(val side: Int) : Shape()

fun Shape.area(): Int =
    when (this) {
        is Box -> 1
        else -> 0
    }

fun probe(): String = "" + Box(3).area() + "," + Shape().area()
