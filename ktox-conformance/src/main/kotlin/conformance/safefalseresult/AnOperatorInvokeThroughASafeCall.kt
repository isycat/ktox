package conformance.safefalseresult.anoperatorinvokethroughasafecall

class Pred {
    operator fun invoke(): Boolean = false
}

class Box(val pred: Pred)

fun makeBox(): Box? = Box(Pred())

fun probe(): String {
    val b = makeBox()
    return "" + b?.pred?.invoke() + "," + b?.pred()
}
