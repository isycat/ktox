package conformance.languageshapes9.enumsconstructorpropertieswithacomputedgetteracompanionovere

enum class Planet(val mass: Double, val radius: Double) {
    MERCURY(3.303e23, 2.4397e6),
    EARTH(5.976e24, 6.37814e6),
    ;

    val gravity: Double get() = 6.67300E-11 * mass / (radius * radius)

    companion object {
        fun heaviest(): Planet = entries.maxByOrNull { it.mass }!!
    }
}

enum class Op {
    ADD {
        override fun apply(a: Int, b: Int): Int = a + b
    },
    MUL {
        override fun apply(a: Int, b: Int): Int = a * b
    },
    ;

    abstract fun apply(a: Int, b: Int): Int
}

fun probe(): String {
    val g = (Planet.EARTH.gravity * 100).toInt()
    val h = Planet.heaviest()
    val names = Planet.entries.joinToString(",") { it.name.lowercase() }
    val byName = Planet.valueOf("MERCURY").ordinal
    val generic = enumValueOf<Op>("MUL").apply(6, 7)
    val ops = Op.entries.map { it.apply(3, 4) }
    val cmp = Op.ADD < Op.MUL
    val w =
        when (h) {
            Planet.MERCURY -> "small"
            Planet.EARTH -> "home"
        }
    return "" + g + h + names + byName + generic + ops + cmp + w
}
