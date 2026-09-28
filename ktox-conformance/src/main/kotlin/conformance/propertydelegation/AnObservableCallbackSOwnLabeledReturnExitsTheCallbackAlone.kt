package conformance.propertydelegation.anobservablecallbacksownlabeledreturnexitsthecallbackalone

import kotlin.properties.Delegates

class Observed {
    var log = ""
    var watched: String by Delegates.observable("init") { _, old, new ->
        if (new == "skip") return@observable
        log = log + old + ">" + new + "|"
    }
}

fun probe(): String {
    val o = Observed()
    o.watched = "a"
    o.watched = "skip"
    return o.watched + "/" + o.log
}
