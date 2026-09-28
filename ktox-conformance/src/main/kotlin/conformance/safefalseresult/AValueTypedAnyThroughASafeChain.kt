package conformance.safefalseresult.avaluetypedanythroughasafechain

class AnyBox(val v: Any)

class AnyShelf(val box: AnyBox?)

fun makeShelf(): AnyShelf? = AnyShelf(AnyBox(false))

fun probe(): String {
    val a = makeShelf()
    return "" + a?.box?.v + "," + (a?.box?.v == false)
}
