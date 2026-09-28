package conformance.constructorparameterinitializer.anordinarypropertyreadsaconstructorparameter

class Wrap(n: Int) {
    val label: String = "w" + n
}

fun probe(): String = Wrap(2).label
