package conformance.lazycaching.amemberlazynullcomputesonce3

var runs = 0

class Holder {
    val cached: String? by lazy {
        runs += 1
        null
    }
}

fun probe(): String {
    val h = Holder()
    return "" + h.cached + "/" + h.cached + "/" + runs
}
