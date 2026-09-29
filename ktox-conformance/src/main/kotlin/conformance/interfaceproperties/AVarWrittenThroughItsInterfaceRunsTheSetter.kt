package conformance.interfaceproperties.avarwrittenthroughitsinterfacerunsthesetter

interface Gauge {
    var level: Int
}

class Plain(override var level: Int) : Gauge

class Clamped : Gauge {
    var writes = 0
    private var held = 0

    override var level: Int
        get() = held
        set(value) {
            writes += 1
            held = if (value > 10) 10 else value
        }
}

class Doubled : Gauge {
    override var level: Int = 1
        set(value) {
            field = value * 2
        }
}

fun fill(gauge: Gauge, to: Int): Int {
    gauge.level = to
    gauge.level += 1
    return gauge.level
}

fun probe(): String {
    val clamped = Clamped()
    return "" + fill(Plain(1), 50) + "," + fill(clamped, 50) + "," + clamped.writes + "," + fill(clamped, 3) + "," + clamped.writes + "," + fill(Doubled(), 4)
}
