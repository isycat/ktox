package conformance.intwrap.apropertyandanarrayslotwrapthroughtheircompoundassignment

class Counter(var n: Int)

fun probe(): String {
    val c = Counter(Int.MAX_VALUE)
    c.n += 1
    val slots = intArrayOf(Int.MAX_VALUE, 3)
    slots[0] += 2
    slots[1] *= 1000000000
    return "${c.n}|${slots[0]}|${slots[1]}"
}
