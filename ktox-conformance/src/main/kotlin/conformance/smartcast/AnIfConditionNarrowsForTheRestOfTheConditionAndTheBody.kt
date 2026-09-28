package conformance.smartcast.anifconditionnarrowsfortherestoftheconditionandthebody

open class Shape
class Box(val side: Int) : Shape()

fun widest(shapes: List<Shape>): Int {
    var widest = 0
    for (shape in shapes) {
        if (shape is Box && shape.side > widest) widest = shape.side
    }
    return widest
}

fun probe(): String = "${widest(listOf(Box(2), Shape(), Box(7), Box(3)))}"
