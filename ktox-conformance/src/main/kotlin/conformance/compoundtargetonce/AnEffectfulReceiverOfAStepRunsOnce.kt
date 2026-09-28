package conformance.compoundtargetonce.aneffectfulreceiverofasteprunsonce

class Counter(var n: Int)

var picks = 0
val counter = Counter(0)

fun pick(): Counter {
    picks += 1
    return counter
}

fun probe(): String {
    pick().n++
    pick().n--
    ++pick().n
    return "${counter.n}|$picks"
}
