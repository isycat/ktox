package conformance.languageshapes6.propertydelegationacustomgetvalueandsetvaluedelegateandlazy

import kotlin.reflect.KProperty

class Counted(private var value: Int) {
    var reads = 0
    operator fun getValue(thisRef: Any?, property: KProperty<*>): Int {
        reads += 1
        return value
    }
    operator fun setValue(thisRef: Any?, property: KProperty<*>, v: Int) {
        value = v
    }
}

class Holder {
    val counted = Counted(10)
    var x: Int by counted
    val heavy: String by lazy { "built" + x }
    val name: String by lazy { "n" }
}

fun probe(): String {
    val h = Holder()
    val a = h.x
    h.x = 5
    val b = h.x
    return "" + a + b + h.counted.reads + "|" + h.heavy + h.heavy + "|" + h.name
}
