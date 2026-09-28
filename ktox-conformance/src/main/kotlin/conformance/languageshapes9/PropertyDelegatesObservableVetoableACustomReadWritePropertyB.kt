package conformance.languageshapes9.propertydelegatesobservablevetoableacustomreadwritepropertyb

import kotlin.properties.Delegates
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class Clamped(private val max: Int) : ReadWriteProperty<Any?, Int> {
    private var value = 0

    override fun getValue(thisRef: Any?, property: KProperty<*>): Int = value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
        this.value = if (value > max) max else value
    }
}

class Settings(map: Map<String, Any?>) {
    val theme: String by map
    val size: Int by map
}

class Tracker {
    val changes = mutableListOf<String>()
    var level: Int by Delegates.observable(1) { _, old, new -> changes.add("" + old + ">" + new) }
    var positive: Int by Delegates.vetoable(1) { _, _, new -> new > 0 }
    var capped: Int by Clamped(10)
}

fun probe(): String {
    val t = Tracker()
    t.level = 2
    t.level = 5
    t.positive = -4
    t.positive = 3
    t.capped = 50
    val s = Settings(mapOf("theme" to "dark", "size" to 12))
    var computed = 0
    val lazyValue by lazy {
        computed++
        "L"
    }
    val first = lazyValue + lazyValue
    return "" + t.changes + t.level + t.positive + t.capped + "|" + s.theme + s.size + "|" + first + computed
}
