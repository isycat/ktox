package conformance.intwrap.acompoundassignmentonaneffectfullvaluerunstheeffectonce

var reads = 0
val slots = intArrayOf(Int.MAX_VALUE, 3)

fun pick(): IntArray {
    reads += 1
    return slots
}

fun probe(): String {
    pick()[0] += 2
    pick()[1] *= 1000000000
    return "${slots[0]}|${slots[1]}|$reads"
}
