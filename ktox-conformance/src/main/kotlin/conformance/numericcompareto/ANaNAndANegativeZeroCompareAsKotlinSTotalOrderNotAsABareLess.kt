package conformance.numericcompareto.ananandanegativezerocompareaskotlinstotalordernotasabareless

fun probe(): String {
    val nan = 0.0 / 0.0
    return "" + nan.compareTo(1.0) + "," + 1.0.compareTo(nan) + "," + nan.compareTo(nan) +
        "," + (-0.0).compareTo(0.0) + "," + 0.0.compareTo(-0.0) + "," + 0.0.compareTo(0.0)
}
