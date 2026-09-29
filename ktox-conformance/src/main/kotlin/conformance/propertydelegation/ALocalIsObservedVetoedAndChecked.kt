package conformance.propertydelegation.alocalisobservedvetoedandchecked

import kotlin.properties.Delegates

fun probe(): String {
    var seen = ""
    var watched: String by Delegates.observable("i") { property, old, new -> seen += property.name + ":" + old + ">" + new + ";" }
    var even: Int by Delegates.vetoable(0) { _, _, new -> new % 2 == 0 }
    var late: String by Delegates.notNull()
    watched = "a"
    watched += "b"
    even = 3
    even = 4
    even += 2
    val early =
        try {
            late
        } catch (e: IllegalStateException) {
            "unset"
        }
    late = "set"
    return watched + "," + seen + "," + even + "," + early + "," + late
}
