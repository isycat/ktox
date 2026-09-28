package conformance.lazycaching.acompanionlazycomputesonce

var runs = 0

class Registry {
    companion object {
        val slots: Int by lazy {
            runs += 1
            42
        }
    }
}

fun probe(): String {
    val first = Registry.slots
    val second = Registry.slots
    return "${first}/${second}/${runs}"
}
