package conformance.stringification.asimplenametemplateentryresolvesthroughcoreliketheblockform

var runs = 0

val cached: Int by lazy {
    runs += 1
    7
}

fun probe(): String {
    val warm = cached
    return "$warm/$cached/$runs"
}
