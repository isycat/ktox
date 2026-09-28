package conformance.lazycaching.alazynullcomputesonce

var runs = 0

val cached: String? by lazy {
    runs += 1
    null
}

fun probe(): String {
    val first = cached
    val second = cached
    return "${first}/${second}/${runs}"
}
