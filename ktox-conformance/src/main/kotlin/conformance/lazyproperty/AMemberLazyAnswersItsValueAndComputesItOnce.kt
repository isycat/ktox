package conformance.lazyproperty.amemberlazyanswersitsvalueandcomputesitonce

var evaluations = 0

fun compute(): Int {
    evaluations += 1
    return 42
}

class Holder {
    val value: Int by lazy { compute() }
}

fun probe(): String {
    val holder = Holder()
    return "${holder.value}/${holder.value}/$evaluations"
}
