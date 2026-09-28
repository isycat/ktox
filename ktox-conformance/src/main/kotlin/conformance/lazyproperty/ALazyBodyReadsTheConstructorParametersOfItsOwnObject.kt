package conformance.lazyproperty.alazybodyreadstheconstructorparametersofitsownobject

class Holder(val seed: Int) {
    val scaled: Int by lazy { seed * 10 }
}

fun probe(): String = "${Holder(4).scaled}"
