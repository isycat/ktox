package conformance.plaintargetruntime.astringbuilderrunsontheplaintarget

fun probe(): String {
    val sb = StringBuilder()
    sb.append("a")
    sb.append(1)
    return sb.toString()
}
