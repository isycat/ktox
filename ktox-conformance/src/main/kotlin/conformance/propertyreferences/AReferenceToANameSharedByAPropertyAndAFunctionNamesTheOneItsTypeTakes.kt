package conformance.propertyreferences.areferencetoanamesharedbyapropertyandafunctionnamestheoneitstypetakes

class Reg(val twice: Int) {
    fun twice(x: Int): Int = x * 2
}

object Cfg {
    val scale: Int = 3

    fun scale(x: Int): Int = x * 10
}

fun applyTo(f: (Int) -> Int, v: Int): Int = f(v)

fun read(f: () -> Int): Int = f()

fun probe(): String {
    val r = Reg(5)
    val f: (Int) -> Int = r::twice
    val p: () -> Int = r::twice
    val g: (Reg, Int) -> Int = Reg::twice
    val h: (Reg) -> Int = Reg::twice
    return "" + f(3) + "," + p() + "," + g(r, 4) + "," + h(r) + "," + applyTo(r::twice, 6) + "," + read(r::twice) +
        "," + applyTo(Cfg::scale, 2) + "," + read(Cfg::scale)
}
