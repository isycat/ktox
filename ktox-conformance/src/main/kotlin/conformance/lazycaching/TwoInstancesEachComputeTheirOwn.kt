package conformance.lazycaching.twoinstanceseachcomputetheirown

var runs = 0

class Holder(val n: Int) {
    val cached: Int by lazy {
        runs += 1
        n
    }
}

fun probe(): String {
    val first = Holder(1).cached
    val second = Holder(2).cached
    return "${first}/${second}/${runs}"
}
