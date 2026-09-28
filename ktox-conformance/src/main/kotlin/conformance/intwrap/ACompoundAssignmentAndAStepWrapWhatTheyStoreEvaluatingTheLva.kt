package conformance.intwrap.acompoundassignmentandastepwrapwhattheystoreevaluatingthelva

var reads = 0
val slots = intArrayOf(Int.MAX_VALUE, 3)

fun pick(): IntArray {
    reads += 1
    return slots
}

fun probe(): String {
    var x = Int.MAX_VALUE
    x += 1
    var p = 100000
    p *= 100000
    var i = Int.MAX_VALUE
    i++
    var j = Int.MIN_VALUE
    --j
    pick()[0] += 2
    return "$x|$p|$i|$j|${slots[0]}|$reads"
}
