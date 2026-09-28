package conformance.lazyproperty.anobjectslazyanswersitsvalue

fun compute(): Int = 7

object Registry {
    val entries: Int by lazy { compute() }
}

fun probe(): String = "${Registry.entries}"
