package conformance.nestedclassifieremission.enumentriesarenotemittedasclasses

enum class Weather(val wire: String) {
    SUN("sun"),
    RAIN("rain"),
}

fun probe(): String = Weather.SUN.wire
