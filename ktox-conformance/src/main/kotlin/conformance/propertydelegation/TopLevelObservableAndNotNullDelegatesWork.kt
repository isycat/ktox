package conformance.propertydelegation.toplevelobservableandnotnulldelegateswork

import kotlin.properties.Delegates

var topLog = ""

var topWatched: String by Delegates.observable("t") { p, old, new ->
    topLog = topLog + p.name + ":" + old + ">" + new + "|"
}

var seed: Int by Delegates.notNull()

fun probe(): String {
    val before = topWatched
    topWatched = "x"
    var unassigned = "?"
    try {
        unassigned = "" + seed
    } catch (e: Exception) {
        unassigned = "THREW"
    }
    seed = 9
    return before + "/" + topLog + unassigned + "/" + seed
}
