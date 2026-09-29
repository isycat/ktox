package conformance.propertydelegation.alocalreadsandwritesthroughitsdelegate

import kotlin.reflect.KProperty

var log = ""

class Const(private val v: String) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v + ":" + property.name
}

class Counted(private var held: Int) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): Int {
        log += "g"
        return held
    }

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
        log += "s"
        held = value
    }
}

fun probe(): String {
    val v: String by Const("loc")
    var n: Int by Counted(2147483646)
    n += 1
    n++
    val old = n--
    val new = ++n
    n = n - 5
    val settings = mutableMapOf<String, Any?>("size" to 3, "title" to "t")
    val size: Int by settings
    var title: String by settings
    title = title + size
    val doubled = { n * 2 }
    return v + "," + n + "," + old + "," + new + "," + doubled() + "," + title + "," + settings["title"] + "," + log
}
