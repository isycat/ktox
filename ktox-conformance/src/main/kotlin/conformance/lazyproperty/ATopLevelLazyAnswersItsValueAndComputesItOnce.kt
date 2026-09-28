package conformance.lazyproperty.atoplevellazyanswersitsvalueandcomputesitonce

var evaluations = 0

fun compute(): Int {
    evaluations += 1
    return 9
}

val seed: Int by lazy { compute() }

fun probe(): String = "$seed/$seed/$evaluations"
