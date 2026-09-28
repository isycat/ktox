package conformance.lazycaching.acompanionlazyemitsastaticaccessorandcomputesonce

var runs = 0

class Registry {
    companion object {
        val entries: Int by lazy {
            runs += 1
            42
        }
    }
}

fun probe(): String = "" + Registry.entries + "/" + Registry.entries + "/" + runs
