package conformance.objectsupertype.anobjectsownmethodreadswhatitsbaseconstructorset

abstract class Effect(val wire: String) {
    abstract fun describe(): String
}

object Reflect : Effect("reflect") {
    override fun describe(): String = "up:" + wire
}

fun probe(): String = Reflect.describe()
