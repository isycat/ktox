package conformance.languageshapes10.membersnamedwithatargetskeywordsdefaultnewdeleteandnotunionr

class Gate(val default: Int) {
    val new = default + 1

    var register = 0

    fun delete(): Int = new * 2

    infix fun and(other: Gate): Gate = Gate(default + other.default)

    operator fun not(): Boolean = default == 0

    fun union(): String = "u" + default
}

interface Switch {
    fun or(other: Int): Int
}

class Lever(val base: Int) : Switch {
    override fun or(other: Int): Int = base + other
}

fun probe(): String {
    val g = Gate(2)
    val h = g and Gate(3)
    g.register = 7
    g.register += 1
    val s: Switch = Lever(4)
    return "" + g.default + g.new + g.delete() + h.default + !g + !Gate(0) + g.not() + g.union() + g.register + s.or(5)
}
