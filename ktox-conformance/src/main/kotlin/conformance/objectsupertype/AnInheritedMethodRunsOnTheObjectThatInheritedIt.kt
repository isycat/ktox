package conformance.objectsupertype.aninheritedmethodrunsontheobjectthatinheritedit

abstract class Effect(val wire: String) {
    fun shout(): String = wire.uppercase()
}

object Reflect : Effect("reflect")

fun probe(): String = Reflect.shout()
