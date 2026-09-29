package conformance.enumbody.anentrykeepsstateofitsown

enum class Counter {
    FIRST,
    SECOND,
    ;

    var count = 0

    val seen = mutableListOf<String>()

    fun hit(tag: String): Int {
        count += 1
        seen.add(tag)
        return count
    }
}

fun probe(): String {
    Counter.FIRST.hit("a")
    Counter.FIRST.hit("b")
    Counter.SECOND.hit("c")
    Counter.SECOND.count += 10
    return Counter.entries.joinToString(",") { it.name + it.count + it.seen }
}
