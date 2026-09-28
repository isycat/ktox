package conformance.runtimeownedmember.stringbuilderappendoverloadskeeptheruntimesname

fun probe(): String {
    val sb = StringBuilder()
    sb.append("x")
    sb.append(1)
    return sb.toString()
}
