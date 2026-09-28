package conformance.lazycaching.alazynullcomputesonce2

var runs = 0

val cached: String? by lazy {
    runs += 1
    null
}

fun probe(): String {
    val a = cached
    val b = cached
    return "$a/$b/$runs"
}
