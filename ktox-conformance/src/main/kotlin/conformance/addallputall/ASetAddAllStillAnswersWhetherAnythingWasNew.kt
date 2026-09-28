package conformance.addallputall.asetaddallstillanswerswhetheranythingwasnew

fun probe(): String {
    val s = mutableSetOf(1)
    val addedNew = s.addAll(listOf(1, 2))
    val addedNothing = s.addAll(listOf(1, 2))
    return "" + s.size + "|" + addedNew + "|" + addedNothing
}
