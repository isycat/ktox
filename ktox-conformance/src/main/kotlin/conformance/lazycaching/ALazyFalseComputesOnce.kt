package conformance.lazycaching.alazyfalsecomputesonce

var runs = 0

val cached: Boolean by lazy {
    runs += 1
    false
}

fun probe(): String {
    val first = cached
    val second = cached
    return "${first}/${second}/${runs}"
}
