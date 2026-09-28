package conformance.languageshapes7.abstractandinterfacepropertiesabstractvalopenvalwithsuperint

abstract class Shape(val name: String) {
    abstract val sides: Int
    open val label: String get() = name + sides
    abstract fun area(): Double
    fun summary(): String = label + ":" + area()
}

interface Colored {
    val color: String
    val shade: String get() = color + "-light"
}

class Square(val side: Double) : Shape("square"), Colored {
    override val sides: Int = 4
    override val color: String = "red"
    override fun area(): Double = side * side
}

class Tri(val base: Double, val height: Double) : Shape("tri"), Colored {
    override val sides: Int get() = 3
    override val label: String get() = "T" + super.label
    override val color: String get() = "blue"
    override val shade: String get() = "dark-" + super.shade
    override fun area(): Double = base * height / 2
}

fun probe(): String {
    val shapes: List<Shape> = listOf(Square(2.0), Tri(4.0, 3.0))
    val summaries = shapes.joinToString(";") { it.summary() }
    val colored: List<Colored> = listOf(Square(1.0), Tri(1.0, 1.0))
    val shades = colored.joinToString(";") { it.shade }
    val total = shapes.sumOf { it.sides }
    return summaries + "|" + shades + "|" + total + "|" + shapes.maxByOrNull { it.area() }?.name
}
