package conformance.lazyproperty.amultistatementlazybodyassignsitslastexpression

var evaluations = 0

class Holder {
    val value: Int by lazy {
        evaluations += 1
        40 + 2
    }
}

fun probe(): String {
    val holder = Holder()
    return "${holder.value}/${holder.value}/$evaluations"
}
