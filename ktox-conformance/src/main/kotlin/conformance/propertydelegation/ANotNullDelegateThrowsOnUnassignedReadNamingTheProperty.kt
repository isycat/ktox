package conformance.propertydelegation.anotnulldelegatethrowsonunassignedreadnamingtheproperty

import kotlin.properties.Delegates

class Holder {
    var count: Int by Delegates.notNull()
}

fun probe(): String {
    val h = Holder()
    var unassigned = "?"
    try {
        unassigned = "" + h.count
    } catch (e: Exception) {
        unassigned = if ((e.message ?: "").contains("count")) "THREW:count" else "THREW:?"
    }
    h.count = 42
    return unassigned + "/" + h.count
}
