package conformance.propertydelegation.anobservabledelegatefiresitscallbackaftereverywrite

import kotlin.properties.Delegates

class Observed {
    var log = ""
    var watched: String by Delegates.observable("init") { p, old, new ->
        log = log + p.name + ":" + old + ">" + new + ";cur=" + watched + "|"
    }
}

fun probe(): String {
    val o = Observed()
    val before = o.watched
    o.watched = "a"
    o.watched = "a"
    o.watched = "b"
    return before + "/" + o.log
}
