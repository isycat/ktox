package conformance.propertydelegation.avetoabledelegategatesthewriteonthecallbackslastexpression

import kotlin.properties.Delegates

class Gated {
    var trace = ""
    var level: Int by Delegates.vetoable(5) { _, old, new ->
        trace = trace + old + "->" + new + ";at=" + level + "|"
        new >= old
    }
}

fun probe(): String {
    val g = Gated()
    g.level = 3
    val afterReject = g.level
    g.level = 7
    return "" + afterReject + "/" + g.level + "/" + g.trace
}
