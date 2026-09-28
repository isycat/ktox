package conformance.objectsupertype.anobjectanswersanischeckforitsbaseandfortheinterfacesitdecla

interface RefusesCrits

abstract class Effect(val wire: String)

abstract class Screen(wire: String) : Effect(wire)

object Reflect : Screen("reflect")

object LuckyChant : Effect("luckychant"), RefusesCrits

fun probe(): String {
    val base = Reflect as? Effect
    val parent = Reflect as? Screen
    val marker = LuckyChant as? RefusesCrits
    return "${base != null}/${parent != null}/${marker != null}"
}
