package conformance.constructorparameterinitializer.aninitializercallsaninheritedmember

abstract class Base {
    val made = mutableListOf<String>()

    fun make(n: String): String {
        made.add(n)
        return "<" + n + ">"
    }

    open fun label(): String = "base"
}

class Child(
    p: Int,
) : Base() {
    private val x = make("a")
    val y = make("b" + p) + label()
    val later = { make("c") }

    fun own(n: Int): Int = n * 2

    val z = own(p)
    val seen = x + y + z + later()

    override fun label(): String = "child"
}

class Kept(
    val p: Int,
) : Base() {
    val x = make("k") + p
}

fun probe(): String = Child(3).seen + "|" + Child(4).made.joinToString(",") + "|" + Kept(5).x
