package conformance.plaintargetruntime.adownwardrangeruns

fun probe(): String {
    var n = 0
    for (i in 3 downTo 1) n += i
    return n.toString()
}
