package conformance.lazycaching.alazywitharealvaluestillcaches

var runs = 0

val cached: Int by lazy {
    runs += 1
    7
}

fun probe(): String {
    val first = cached
    val second = cached
    return "${first}/${second}/${runs}"
}
