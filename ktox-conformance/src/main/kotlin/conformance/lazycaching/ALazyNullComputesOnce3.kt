package conformance.lazycaching.alazynullcomputesonce3

var runs = 0

val cached: String? by lazy {
    runs += 1
    null
}

fun probe(): String = "" + cached + "/" + cached + "/" + runs
