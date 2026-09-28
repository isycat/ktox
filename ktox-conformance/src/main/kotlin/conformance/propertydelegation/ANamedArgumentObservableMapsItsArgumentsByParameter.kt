package conformance.propertydelegation.anamedargumentobservablemapsitsargumentsbyparameter

import kotlin.properties.Delegates

class Observed {
    var log = ""
    var watched: String by Delegates.observable(
        onChange = { _, old, new -> log = old + ">" + new },
        initialValue = "i",
    )
}

fun probe(): String {
    val o = Observed()
    val before = o.watched
    o.watched = "z"
    return before + "/" + o.log
}
