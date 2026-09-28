package conformance.compoundtargetonce.aneffectfulreceiverofacompoundassignmentrunsonce

class Counter(var n: Int)

var picks = 0
val counter = Counter(5)

fun pick(): Counter {
    picks += 1
    return counter
}

fun probe(): String {
    pick().n += 2
    pick().n -= 1
    pick().n *= 3
    return "${counter.n}|$picks"
}
