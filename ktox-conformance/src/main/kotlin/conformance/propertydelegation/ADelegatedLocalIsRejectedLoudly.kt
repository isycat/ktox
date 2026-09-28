package conformance.propertydelegation.adelegatedlocalisrejectedloudly

import kotlin.reflect.KProperty

class Const(private val v: String) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = v
}

fun probe(): String {
    val v: String by Const("loc")
    return v
}
