package conformance.enumextensionread.abareconstructorpropertyinanextension

enum class Tier(val weight: Int) {
    LOW(1),
    HIGH(5),
}

fun Tier.scaled(x: Int): Int = weight * x

fun probe(): String = "" + Tier.LOW.scaled(3) + "," + Tier.HIGH.scaled(3)
