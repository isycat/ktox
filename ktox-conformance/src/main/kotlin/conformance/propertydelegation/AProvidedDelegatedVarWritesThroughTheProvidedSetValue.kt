package conformance.propertydelegation.aprovideddelegatedvarwritesthroughtheprovidedsetvalue

import kotlin.reflect.KProperty

class HeldVar {
    var cell: String = "init"

    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = cell

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
        cell = value + ":" + property.name
    }
}

class Provider {
    operator fun provideDelegate(thisRef: Any?, property: KProperty<*>): HeldVar = HeldVar()
}

class Box {
    var stored: String by Provider()
}

fun probe(): String {
    val b = Box()
    val first = b.stored
    b.stored = "set"
    return first + "/" + b.stored
}
