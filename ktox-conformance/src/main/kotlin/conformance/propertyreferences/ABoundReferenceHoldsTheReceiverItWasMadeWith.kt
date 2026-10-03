package conformance.propertyreferences.aboundreferenceholdsthereceiveritwasmadewith

class Box(val n: Int) {
    fun plus(x: Int): Int = x + n
}

class Holder(var box: Box)

var made = 0

fun mk(): Box {
    made++
    return Box(7)
}

fun probe(): String {
    val viaFn = mk()::plus
    val viaProp = mk()::n
    val before = made
    val holder = Holder(Box(1))
    val held = holder.box::n
    var box = Box(2)
    val fromVar = box::plus
    holder.box = Box(10)
    box = Box(20)
    return "" + before + "," + viaFn(3) + "," + viaFn(4) + "," + viaProp() + "," + made + "," + held() + "," +
        fromVar(5) + "," + box.n + "," + holder.box.n
}
