package conformance.memberoverloadfaces.aninterfacestubcarriestheoverloadsuffixitsimplementorsemitun

interface Shape {
    fun area(scale: Int): Int

    fun area(label: String): String
}

class Square(val side: Int) : Shape {
    override fun area(scale: Int): Int = side * side * scale

    override fun area(label: String): String = label + ":" + (side * side)
}

fun probe(): String {
    val shape: Shape = Square(3)
    return "" + shape.area(2) + " " + shape.area("sq")
}
