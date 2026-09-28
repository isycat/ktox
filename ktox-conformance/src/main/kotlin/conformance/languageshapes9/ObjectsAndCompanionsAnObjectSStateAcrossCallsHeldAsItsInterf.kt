package conformance.languageshapes9.objectsandcompanionsanobjectsstateacrosscallsheldasitsinterf

interface Shape {
    fun area(): Double
}

object UnitSquare : Shape {
    var measured = 0

    override fun area(): Double {
        measured++
        return 1.0
    }
}

class Registry {
    companion object {
        const val PREFIX = "id-"
        private var next = 0

        fun issue(): String = PREFIX + (next++)
    }

    object Defaults {
        val size = 3
    }
}

fun probe(): String {
    val shapes: List<Shape> = listOf(UnitSquare, UnitSquare)
    val total = shapes.sumOf { it.area() }
    val ids = listOf(Registry.issue(), Registry.issue())
    return "" + total + UnitSquare.measured + ids + Registry.Defaults.size + Registry.PREFIX
}
