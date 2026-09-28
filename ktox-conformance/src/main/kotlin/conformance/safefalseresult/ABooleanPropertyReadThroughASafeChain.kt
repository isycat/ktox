package conformance.safefalseresult.abooleanpropertyreadthroughasafechain

class Flags(val on: Boolean) {
    fun isOn(): Boolean = on
}

class Holder(val flags: Flags?)

fun makeHolder(): Holder? = Holder(Flags(false))

fun probe(): String {
    val h = makeHolder()
    return "" + h?.flags?.on + "," + (h?.flags?.on == false) + "," + h?.flags?.isOn()
}
