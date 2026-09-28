package conformance.lazycaching.alazyfalsecomputesonce3

var runs = 0

val cached: Boolean by lazy {
    runs += 1
    false
}

fun probe(): String = "" + cached + "/" + cached + "/" + runs
