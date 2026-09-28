package conformance.propertydelegation.adelegatedvarwriterunssetvalue

import kotlin.reflect.KProperty

class Box {
    var stored: String = "init"

    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = stored

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
        stored = "set:$value"
    }
}

class Mutable {
    val box = Box()
    var slot: String by box
}

fun probe(): String {
    val m = Mutable()
    val before = m.slot
    m.slot = "x"
    return before + "/" + m.slot
}
