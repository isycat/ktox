package conformance.languageshapes5.sealedclasseswithdataandobjectsubclassesunderanexhaustivewhe

sealed class Shape {
    data class Circle(val r: Double) : Shape()

    data class Rect(val w: Double, val h: Double) : Shape()

    object Empty : Shape()
}

fun area(s: Shape): Double =
    when (s) {
        is Shape.Circle -> 3.0 * s.r * s.r
        is Shape.Rect -> s.w * s.h
        Shape.Empty -> 0.0
    }

fun describe(s: Shape): String =
    when (s) {
        is Shape.Circle -> "circle " + s.r
        is Shape.Rect -> "rect " + s.w + "x" + s.h
        Shape.Empty -> "empty"
    }

fun probe(): String {
    val shapes = listOf(Shape.Circle(1.0), Shape.Rect(2.0, 3.0), Shape.Empty)
    return shapes.joinToString("|") { describe(it) + "=" + area(it) } + "|" + shapes.sumOf { area(it) } + "|" + (Shape.Circle(1.0) == Shape.Circle(1.0))
}
