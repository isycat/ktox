package conformance.propertydelegation.acompanioncustomdelegateemitsastaticaccessor

import kotlin.reflect.KProperty

class Const(private val v: String) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
}

class Registry {
    companion object {
        val entry: String by Const("e")
    }
}

fun probe(): String = Registry.entry
