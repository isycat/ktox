package conformance.smartcast.anarrowedreferenceisstillthebasewherethebaseiswanted

open class Shape
class Box(val side: Int) : Shape()

fun area(shape: Shape): Int = if (shape is Box) shape.side * shape.side else 0

fun keep(shape: Shape): Shape = if (shape is Box) shape else shape

fun probe(): String = "${area(Box(3))},${area(keep(Box(5)))}"
