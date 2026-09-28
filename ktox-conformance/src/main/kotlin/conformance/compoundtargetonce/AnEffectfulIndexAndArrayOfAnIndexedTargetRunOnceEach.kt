package conformance.compoundtargetonce.aneffectfulindexandarrayofanindexedtargetrunonceeach

var slotReads = 0
var arrayReads = 0
val slots = intArrayOf(10, 20, 30)

fun which(): Int {
    slotReads += 1
    return 1
}

fun arr(): IntArray {
    arrayReads += 1
    return slots
}

fun probe(): String {
    arr()[which()] += 5
    slots[which()] *= 2
    return "${slots.joinToString()}|$slotReads|$arrayReads"
}
