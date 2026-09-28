package conformance.lazycaching.amemberlazynullcomputesonce

var runs = 0

class Holder {
    val cached: String? by lazy {
        runs += 1
        null
    }
}

fun probe(): String {
    val h = Holder()
    val first = h.cached
    val second = h.cached
    return "${first}/${second}/${runs}"
}
