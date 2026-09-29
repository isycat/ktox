package conformance.enumbody.anentrystepsitsownstate

enum class Meter(val start: Int) {
    SLOW(1),
    FAST(10),
    ;

    var reading = start

    var ticks: Int = 0
        private set

    val history = mutableListOf<Int>()

    fun tick(): Int {
        ticks++
        reading += start
        history += reading
        return reading
    }

    fun reset() {
        reading = start
        history.clear()
    }
}

fun probe(): String {
    Meter.SLOW.tick()
    Meter.SLOW.tick()
    Meter.FAST.tick()
    val before = Meter.entries.joinToString(",") { "" + it.reading + ":" + it.ticks + ":" + it.history }
    Meter.SLOW.reset()
    Meter.FAST.reading -= 5
    Meter.FAST.reading++
    return before + "|" + Meter.entries.joinToString(",") { "" + it.reading + ":" + it.ticks + ":" + it.history }
}
