package conformance.smartcast.awhenbranchreadsthenarrowedtypesmember

open class Shape
class Box(val side: Int) : Shape()

fun describe(shape: Shape): String =
    when (shape) {
        is Box -> "box ${shape.side}"
        else -> "shape"
    }

fun probe(): String = describe(Box(4)) + "," + describe(Shape())
