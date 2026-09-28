package conformance.lazycaching.twoinstanceseachcomputetheirown3

var runs = 0

class Holder(val n: Int) {
    val cached: Int by lazy {
        runs += 1
        n
    }
}

fun probe(): String = "" + Holder(1).cached + "/" + Holder(2).cached + "/" + runs
