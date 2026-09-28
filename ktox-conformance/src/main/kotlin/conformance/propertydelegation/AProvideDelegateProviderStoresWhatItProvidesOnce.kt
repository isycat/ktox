package conformance.propertydelegation.aprovidedelegateproviderstoreswhatitprovidesonce

import kotlin.reflect.KProperty

var made = 0

class Held(private val v: String) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "$v:${property.name}"
}

class Provider(private val v: String) {
    operator fun provideDelegate(thisRef: Any?, property: KProperty<*>): Held {
        if (property.name == "tag") made = made + 1
        return Held(v + "@" + property.name)
    }
}

class Tagged {
    val tag: String by Provider("real")
}

val topTag: String by Provider("top")

fun probe(): String {
    val t = Tagged()
    return t.tag + "/" + t.tag + "/" + topTag + "/" + made
}
