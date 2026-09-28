package conformance.runtimeownedmember.hashmapremoveonaclassfieldlowerstotheruntimesremovekey

class Npcs {
    private val scripted = HashMap<String, String>()

    fun converse(unitName: String, promptId: String) {
        scripted[unitName] = promptId
    }

    fun endScript(unitName: String): String? = scripted.remove(unitName)

    fun owns(unitName: String): Boolean = scripted.containsKey(unitName)
}

fun probe(): String {
    val npcs = Npcs()
    npcs.converse("tinker", "greet")
    val ended = npcs.endScript("tinker")
    return (ended ?: "-") + " " + npcs.owns("tinker") + " " + (npcs.endScript("tinker") ?: "-")
}
