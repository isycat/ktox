package conformance.propertydelegation.animportaliaseddelegatesfactoryinlineslikethequalifiedspelli

import kotlin.properties.Delegates.observable as watch

class Tracked {
    val seen = mutableListOf<String>()

    var value: String by watch("init") { _, old, new -> seen.add(old + "->" + new) }
}

fun probe(): String {
    val t = Tracked()
    val first = t.value
    t.value = "a"
    t.value = "b"
    return first + ">" + "a" + ">" + t.value + "/seen:" + t.seen.joinToString(",")
}
