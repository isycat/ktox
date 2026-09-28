package conformance.languageshapes3.anabstractbaseopenoverridesandsupercalls

abstract class Shape(val name: String) {
    abstract fun area(): Int

    open fun describe(): String = name + ":" + area()

    fun twice(): Int = area() * 2
}

open class Rect(val w: Int, val h: Int) : Shape("rect") {
    override fun area(): Int = w * h

    override fun describe(): String = super.describe() + "!"
}

class Square(side: Int) : Rect(side, side) {
    override fun describe(): String = "sq " + super.describe()
}

class Circle(val r: Int) : Shape("circle") {
    override fun area(): Int = 3 * r * r
}

fun probe(): String {
    val shapes: List<Shape> = listOf(Rect(2, 3), Square(2), Circle(1))
    return shapes.joinToString(",") { it.describe() } + "|" + shapes.sumOf { it.twice() } + "|" + shapes.filterIsInstance<Rect>().size + "|" + (shapes[1] is Rect) + (shapes[2] is Rect)
}
