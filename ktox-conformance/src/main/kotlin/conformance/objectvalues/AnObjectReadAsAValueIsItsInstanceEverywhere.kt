package conformance.objectvalues.anobjectreadasavalueisitsinstanceeverywhere

interface Shape {
    fun name(): String
}

object Square : Shape {
    var touched = 0

    override fun name() = "square"
}

object Holder {
    object Inner : Shape {
        override fun name() = "inner"
    }
}

fun Shape.describe(): String = "<" + name() + ">"

fun same(
    a: Any,
    b: Any,
): Boolean = a === b

fun pick(flag: Boolean): Shape = if (flag) Square else Holder.Inner

fun probe(): String {
    val held: Shape = Square
    val heldAny: Any = Square
    val list = listOf<Shape>(Square, Holder.Inner, Square)
    val branch =
        when (pick(true)) {
            Square -> "square-branch"
            else -> "other"
        }
    Square.touched += 1
    held.let { (it as Square).touched += 1 }
    return listOf(
        held.name(),
        list.joinToString(",") { it.name() },
        same(held, Square).toString(),
        (list[0] === list[2]).toString(),
        (heldAny == Square).toString(),
        (list[1] == Holder.Inner).toString(),
        Square.describe(),
        Holder.Inner.describe(),
        branch,
        pick(false).name(),
        Square.let { it.name() },
        Square.equals(held).toString(),
        Square.touched.toString(),
    ).joinToString("|")
}
