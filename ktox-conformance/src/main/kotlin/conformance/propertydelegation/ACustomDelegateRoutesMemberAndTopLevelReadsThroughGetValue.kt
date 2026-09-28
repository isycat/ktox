package conformance.propertydelegation.acustomdelegateroutesmemberandtoplevelreadsthroughgetvalue

import kotlin.reflect.KProperty

class Const(private val v: String) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "$v:${property.name}"
}

class Tagged {
    val tag: String by Const("real")
}

val topTag: String by Const("top")

fun probe(): String = Tagged().tag + "/" + topTag
