package conformance.propertydelegation.acompanionnotnulldelegateemitsastaticaccessor

import kotlin.properties.Delegates

class Registry {
    companion object {
        var entry: String by Delegates.notNull()
    }
}

fun probe(): String {
    var unassigned = "?"
    try {
        unassigned = Registry.entry
    } catch (e: Exception) {
        unassigned = "THREW"
    }
    Registry.entry = "e"
    return unassigned + "/" + Registry.entry
}
