package conformance.objectsupertype.anobjectcarriestheconstructorpropertiesitsbasedeclares

abstract class Effect(val wire: String, val turns: Int = 5)

object Reflect : Effect("reflect")

object Tailwind : Effect("tailwind", turns = 4)

fun probe(): String = "${Reflect.wire}/${Reflect.turns}/${Tailwind.wire}/${Tailwind.turns}"
