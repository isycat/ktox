package conformance.exhaustivewhen.anexhaustivewhenanswersfromitsbranches

enum class Weather { SUN, RAIN, SNOW }

sealed class Shape

class Circle(val r: Int) : Shape()

class Square(val side: Int) : Shape()

class Forecast(val weather: Weather?) {
    fun heal(): Int =
        when (weather) {
            Weather.SUN -> 3
            null -> 2
            Weather.RAIN, Weather.SNOW -> 1
        }

    val label: String
        get() =
            when (weather) {
                Weather.SUN -> "sunny"
                Weather.RAIN -> "wet"
                Weather.SNOW -> "cold"
                null -> "clear"
            }
}

fun area(shape: Shape): Int {
    return when (shape) {
        is Circle -> shape.r * shape.r * 3
        is Square -> shape.side * shape.side
    }
}

fun flag(b: Boolean): String = when (b) {
    true -> "yes"
    false -> "no"
}

fun bound(w: Weather): Int =
    when (val code = w.ordinal) {
        0 -> code + 10
        1 -> code + 20
        else -> code + 30
    }

fun probe(): String {
    var total = 0
    for (w in Weather.values()) total += Forecast(w).heal()
    return "" + Forecast(Weather.SUN).heal() + Forecast(null).heal() + Forecast(Weather.RAIN).label +
        Forecast(null).label + area(Circle(2)) + area(Square(3)) + flag(true) + flag(false) + total +
        bound(Weather.SNOW) + bound(Weather.SUN)
}
