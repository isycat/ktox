package conformance.enumbody.anentrybodydeclaresmembersofitsown

enum class Shape {
    SQUARE {
        private val sides = 4

        private fun describe(): String = "square of " + sides

        override fun area(size: Int): Int = size * size

        override fun title(): String = describe()
    },
    LINE {
        override fun area(size: Int): Int = 0
    },
    ;

    abstract fun area(size: Int): Int

    open fun title(): String = "a " + name.lowercase()
}

fun probe(): String = Shape.entries.joinToString(",") { it.title() + ":" + it.area(3) }
