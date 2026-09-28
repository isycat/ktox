package conformance.lazycaching.amemberlazynullcomputesonce2

var runs = 0

class Holder {
    val cached: String? by lazy {
        runs += 1
        null
    }
}

fun probe(): String {
    val h = Holder()
    val a = h.cached
    val b = h.cached
    return "$a/$b/$runs"
}
