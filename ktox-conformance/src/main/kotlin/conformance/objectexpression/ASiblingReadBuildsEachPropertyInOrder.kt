package conformance.objectexpression.asiblingreadbuildseachpropertyinorder

class Scale(val factor: Int) {
    fun table(): String {
        val o =
            object {
                val a = factor
                val b = a + 1
                val c = a * b + factor

                fun sum(): Int = a + b + c
            }
        return "" + o.a + "," + o.b + "," + o.c + "," + o.sum()
    }
}

fun probe(): String {
    val plain = object { val x = 2; val y = x * 3 }
    return Scale(3).table() + "," + plain.y
}
