package conformance.lazycaching.alazyfalsecomputesonce2

var runs = 0

val cached: Boolean by lazy {
    runs += 1
    false
}

fun probe(): String {
    val a = cached
    val b = cached
    return "$a/$b/$runs"
}
