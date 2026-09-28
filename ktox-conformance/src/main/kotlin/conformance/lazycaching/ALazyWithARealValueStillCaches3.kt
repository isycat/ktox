package conformance.lazycaching.alazywitharealvaluestillcaches3

var runs = 0

val cached: Int by lazy {
    runs += 1
    7
}

fun probe(): String = "" + cached + "/" + cached + "/" + runs
